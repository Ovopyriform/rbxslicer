// step2mesh — tessellates a STEP (ISO 10303-21) file into triangle soups, one per solid.
//
//   step2mesh <linear deflection mm> <angular deflection rad>    STEP on stdin, mesh on stdout
//   step2mesh --version
//
// No file path is ever passed in, so no platform's argument encoding or quoting applies to the user's
// file names. Output, all little-endian:
//   "RBXM" | u32 version (1) | u32 part count
//   per part: u32 name length | UTF-8 name | u32 triangle count | float32[9 * triangle count]
//
// Coordinates are millimetres, in the file's own axes: units are converted, axes are never remapped
// (see rbxslicer/COORDINATES.md). Exit code 0 on success; otherwise the last line on stderr says why.
// OpenCASCADE writes its own chatter to stdout, so stdout is pointed at stderr for the whole run and
// the mesh goes to a private duplicate of the original stdout.
// A STEP file split across several files (external references) cannot be followed from a stream.

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <iostream>
#include <sstream>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#else
#include <unistd.h>
#endif

#include <BRepMesh_IncrementalMesh.hxx>
#include <BRep_Builder.hxx>
#include <BRep_Tool.hxx>
#include <IFSelect_ReturnStatus.hxx>
#include <Interface_Static.hxx>
#include <Poly_Triangulation.hxx>
#include <STEPCAFControl_Reader.hxx>
#include <Standard_Failure.hxx>
#include <Standard_Version.hxx>
#include <TCollection_AsciiString.hxx>
#include <TDF_Label.hxx>
#include <TDF_LabelSequence.hxx>
#include <TDataStd_Name.hxx>
#include <TDocStd_Document.hxx>
#include <TopExp_Explorer.hxx>
#include <TopLoc_Location.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Compound.hxx>
#include <TopoDS_Face.hxx>
#include <TopoDS_Shape.hxx>
#include <UnitsMethods_LengthUnit.hxx>
#include <XCAFDoc_DocumentTool.hxx>
#include <XCAFDoc_ShapeTool.hxx>

namespace
{
	struct Part
	{
		std::string name;
		std::vector<float> vertices;
	};

	std::string labelName(const TDF_Label& label)
	{
		Handle(TDataStd_Name) name;
		if (!label.FindAttribute(TDataStd_Name::GetID(), name))
			return std::string();
		return std::string(TCollection_AsciiString(name->Get()).ToCString());
	}

	/** Appends every face of the shape to the vertex list, wound so normals point out of the solid. */
	void appendTriangles(const TopoDS_Shape& shape, std::vector<float>& vertices, int& unmeshedFaces)
	{
		for (TopExp_Explorer faces(shape, TopAbs_FACE); faces.More(); faces.Next())
		{
			const TopoDS_Face& face = TopoDS::Face(faces.Current());
			TopLoc_Location location;
			const Handle(Poly_Triangulation)& triangulation = BRep_Tool::Triangulation(face, location);
			if (triangulation.IsNull())
			{
				unmeshedFaces++;
				continue;
			}

			const gp_Trsf transform = location.Transformation();
			// A reversed face and a mirroring placement each flip the winding, so both together cancel.
			const bool flip = (face.Orientation() == TopAbs_REVERSED) != transform.IsNegative();
			for (int i = 1; i <= triangulation->NbTriangles(); i++)
			{
				int a = 0, b = 0, c = 0;
				triangulation->Triangle(i).Get(a, b, c);
				if (flip)
					std::swap(b, c);
				for (int node : { a, b, c })
				{
					const gp_Pnt point = triangulation->Node(node).Transformed(transform);
					vertices.push_back(static_cast<float>(point.X()));
					vertices.push_back(static_cast<float>(point.Y()));
					vertices.push_back(static_cast<float>(point.Z()));
				}
			}
		}
	}

	void addPart(const TopoDS_Shape& shape, const std::string& name, std::vector<Part>& parts, int& unmeshedFaces)
	{
		Part part { name, {} };
		appendTriangles(shape, part.vertices, unmeshedFaces);
		if (!part.vertices.empty())
			parts.push_back(std::move(part));
	}

	/**
	 * One part per solid, then per shell outside any solid, then one for whatever faces are left, so
	 * surface models still import and nothing in the shape is dropped.
	 */
	void addShape(const TopoDS_Shape& shape, const std::string& name, double linear, double angular,
			std::vector<Part>& parts, int& unmeshedFaces)
	{
		BRepMesh_IncrementalMesh mesher(shape, linear, Standard_False, angular, Standard_False);

		for (TopExp_Explorer solids(shape, TopAbs_SOLID); solids.More(); solids.Next())
			addPart(solids.Current(), name, parts, unmeshedFaces);
		for (TopExp_Explorer shells(shape, TopAbs_SHELL, TopAbs_SOLID); shells.More(); shells.Next())
			addPart(shells.Current(), name, parts, unmeshedFaces);

		BRep_Builder builder;
		TopoDS_Compound looseFaces;
		builder.MakeCompound(looseFaces);
		for (TopExp_Explorer faces(shape, TopAbs_FACE, TopAbs_SHELL); faces.More(); faces.Next())
			builder.Add(looseFaces, faces.Current());
		addPart(looseFaces, name, parts, unmeshedFaces);
	}

	/** Walks the assembly tree, accumulating each instance's placement down to its simple shapes. */
	void walk(const TDF_Label& label, const TopLoc_Location& location, const std::string& instanceName, int depth,
			double linear, double angular, std::vector<Part>& parts, int& unmeshedFaces)
	{
		if (depth > 64)
			throw std::runtime_error("assembly nesting is too deep (is it cyclic?)");

		if (XCAFDoc_ShapeTool::IsAssembly(label))
		{
			TDF_LabelSequence components;
			XCAFDoc_ShapeTool::GetComponents(label, components);
			for (int i = 1; i <= components.Length(); i++)
			{
				const TDF_Label& component = components.Value(i);
				TDF_Label referred;
				if (!XCAFDoc_ShapeTool::GetReferredShape(component, referred))
					continue;
				walk(referred, location * XCAFDoc_ShapeTool::GetLocation(component), labelName(component), depth + 1,
						linear, angular, parts, unmeshedFaces);
			}
			return;
		}

		const TopoDS_Shape shape = XCAFDoc_ShapeTool::GetShape(label);
		if (shape.IsNull())
			return;
		// The product's own name is the meaningful one; instance names are often generated ids.
		const std::string name = labelName(label);
		addShape(shape.Moved(location), name.empty() ? instanceName : name, linear, angular, parts, unmeshedFaces);
	}

	std::vector<Part> tessellate(std::istream& input, double linear, double angular, int& unmeshedFaces)
	{
		Handle(TDocStd_Document) document = new TDocStd_Document("BinXCAF");
		XCAFDoc_DocumentTool::SetLengthUnit(document, 1.0, UnitsMethods_LengthUnit_Millimeter);

		STEPCAFControl_Reader reader;
		reader.SetNameMode(true);
		Interface_Static::SetCVal("xstep.cascade.unit", "MM");

		if (reader.ReadStream("stdin.step", input) != IFSelect_RetDone)
			throw std::runtime_error("not a readable STEP file");
		if (!reader.Transfer(document))
			throw std::runtime_error("STEP file holds no transferable geometry");

		Handle(XCAFDoc_ShapeTool) shapes = XCAFDoc_DocumentTool::ShapeTool(document->Main());
		TDF_LabelSequence roots;
		shapes->GetFreeShapes(roots);

		std::vector<Part> parts;
		for (int i = 1; i <= roots.Length(); i++)
			walk(roots.Value(i), TopLoc_Location(), std::string(), 0, linear, angular, parts, unmeshedFaces);

		if (parts.empty())
			throw std::runtime_error("STEP file holds no surfaces to tessellate");
		return parts;
	}

	/** @return a binary stream on the original stdout, after which anything printed to stdout goes to stderr */
	FILE* claimStdout()
	{
#ifdef _WIN32
		_setmode(0, _O_BINARY);
		const int result = _dup(1);
		if (result < 0 || _dup2(2, 1) < 0)
			throw std::runtime_error("could not redirect stdout");
		_setmode(result, _O_BINARY);
		FILE* out = _fdopen(result, "wb");
#else
		const int result = dup(1);
		if (result < 0 || dup2(2, 1) < 0)
			throw std::runtime_error("could not redirect stdout");
		FILE* out = fdopen(result, "wb");
#endif
		if (out == nullptr)
			throw std::runtime_error("could not open stdout");
		return out;
	}

	/** Reads all of stdin: the parser gets a seekable stream, and the writer on the other end never stalls. */
	std::stringstream readStdin()
	{
		std::stringstream input(std::ios::in | std::ios::out | std::ios::binary);
		char buffer[1 << 16];
		size_t length;
		while ((length = std::fread(buffer, 1, sizeof buffer, stdin)) > 0)
			input.write(buffer, static_cast<std::streamsize>(length));
		if (std::ferror(stdin))
			throw std::runtime_error("could not read the input");
		return input;
	}

	/** The caller reads the last line of stderr as the reason, so OpenCASCADE's buffered chatter goes first. */
	void flushChatter()
	{
		std::cout.flush();
		std::fflush(stdout);
	}

	void writeBytes(FILE* out, const void* data, size_t length)
	{
		if (length > 0 && std::fwrite(data, 1, length, out) != length)
			throw std::runtime_error("could not write the output");
	}

	void writeU32(FILE* out, uint32_t value)
	{
		const unsigned char bytes[4] = {
				static_cast<unsigned char>(value), static_cast<unsigned char>(value >> 8),
				static_cast<unsigned char>(value >> 16), static_cast<unsigned char>(value >> 24) };
		writeBytes(out, bytes, sizeof bytes);
	}

	// Every supported target (x86_64, arm64) is little-endian, so the floats are written as they sit.
	void write(FILE* out, const std::vector<Part>& parts)
	{
		writeBytes(out, "RBXM", 4);
		writeU32(out, 1);
		writeU32(out, static_cast<uint32_t>(parts.size()));
		for (const Part& part : parts)
		{
			writeU32(out, static_cast<uint32_t>(part.name.size()));
			writeBytes(out, part.name.data(), part.name.size());
			writeU32(out, static_cast<uint32_t>(part.vertices.size() / 9));
			writeBytes(out, part.vertices.data(), part.vertices.size() * sizeof(float));
		}

		if (std::fclose(out) != 0)
			throw std::runtime_error("could not write the output");
	}
}

int main(int argc, char** argv)
{
	if (argc == 2 && std::strcmp(argv[1], "--version") == 0)
	{
		std::cout << "step2mesh (OpenCASCADE " << OCC_VERSION_COMPLETE << ")" << std::endl;
		return 0;
	}
	if (argc != 3)
	{
		std::cerr << "usage: step2mesh <linear deflection mm> <angular deflection rad> < in.step > out.mesh" << std::endl;
		return 2;
	}

	const double linear = std::atof(argv[1]);
	const double angular = std::atof(argv[2]);
	if (!(linear > 0) || !(angular > 0))
	{
		std::cerr << "deflections must be positive" << std::endl;
		return 2;
	}

	try
	{
		FILE* out = claimStdout();
		std::stringstream input = readStdin();
		int unmeshedFaces = 0;
		const std::vector<Part> parts = tessellate(input, linear, angular, unmeshedFaces);
		write(out, parts);
		flushChatter();
		if (unmeshedFaces > 0)
			std::cerr << "warning: " << unmeshedFaces << " face(s) could not be tessellated" << std::endl;
		return 0;
	}
	catch (const Standard_Failure& failure)
	{
		flushChatter();
		std::cerr << "OpenCASCADE error: " << failure.GetMessageString() << std::endl;
	}
	catch (const std::exception& failure)
	{
		flushChatter();
		std::cerr << failure.what() << std::endl;
	}
	return 1;
}
