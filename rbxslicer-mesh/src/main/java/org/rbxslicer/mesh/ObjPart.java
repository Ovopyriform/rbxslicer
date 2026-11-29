package org.rbxslicer.mesh;

/**
 * The faces of an OBJ file that share one object/group name and one material — see
 * {@link ObjMeshReader#readParts(byte[])}.
 *
 * @param objectName argument of the {@code o}/{@code g} line in force, or {@code null} if none
 * @param materialName argument of the {@code usemtl} line in force, or {@code null} if none
 * @param mesh those faces' triangles, in file order and in the file's own frame
 */
public record ObjPart(String objectName, String materialName, TriangleMesh mesh)
{
}
