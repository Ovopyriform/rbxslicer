package org.rbxslicer.model.seed;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;

/**
 * One-time, manually-run tool that bakes a {@code thumbnail.png} into every model of every bundled
 * {@code .rbxmlib} archive. Bundled libraries are read-only at runtime
 * ({@code ModelLibrary#saveThumbnail} throws), so their preview images can only be added to the
 * committed archives themselves; this tool is not run at build time.
 *
 * <p>The PNGs come from {@code rbxslicer-ui}'s {@code ui/scripts/render-bundled-thumbnails.mjs},
 * which renders each model through the same {@code <model-preview>} the model dialog uses.
 * Re-run both tools (render, then this) after anything that rebuilds an archive —
 * {@link SeedArchiveBuilder#build} starts from an empty archive and so drops every thumbnail.
 */
public final class BundledThumbnailWriter
{
	private BundledThumbnailWriter()
	{
	}

	/**
	 * @param archiveDir directory holding the bundled {@code *.rbxmlib} archives (non-recursive)
	 * @param pngDir     directory with one subdirectory per archive (named after the archive file
	 *                   without its extension) holding {@code <modelId>.png}
	 * @return number of thumbnails written
	 * @throws IOException if a model has no PNG, a PNG has no model, or an archive can't be written
	 */
	public static int write(Path archiveDir, Path pngDir) throws IOException
	{
		int count = 0;
		try (DirectoryStream<Path> archives = Files.newDirectoryStream(archiveDir, "*.rbxmlib"))
		{
			for (Path archive : archives)
			{
				String name = archive.getFileName().toString().replaceFirst("\\.rbxmlib$", "");
				Path archivePngDir = pngDir.resolve(name);

				Set<String> unmatchedPngs = new TreeSet<>();
				if (Files.isDirectory(archivePngDir))
				{
					try (DirectoryStream<Path> pngs = Files.newDirectoryStream(archivePngDir, "*.png"))
					{
						for (Path png : pngs)
							unmatchedPngs.add(png.getFileName().toString().replaceFirst("\\.png$", ""));
					}
				}

				List<String> missing = new ArrayList<>();
				for (RbxModel model : RbxmlibArchive.readManifest(archive).getModels())
				{
					Path png = archivePngDir.resolve(model.getId() + ".png");
					if (!Files.isRegularFile(png))
					{
						missing.add(model.getId());
						continue;
					}
					if (!RbxmlibArchive.writeThumbnail(archive, model.getId(), Files.readAllBytes(png)))
						throw new IOException("Model vanished from " + archive + ": " + model.getId());
					unmatchedPngs.remove(model.getId());
					count++;
				}

				if (!missing.isEmpty())
					throw new IOException("No PNG in " + archivePngDir + " for model(s) of " + name + ": " + missing);
				if (!unmatchedPngs.isEmpty())
					throw new IOException("PNG(s) in " + archivePngDir + " match no model of " + name + ": " + unmatchedPngs);
			}
		}
		return count;
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: BundledThumbnailWriter <archiveDir> <pngDir>");
			System.exit(1);
		}

		int count = write(Path.of(args[0]), Path.of(args[1]));
		System.out.println("Wrote " + count + " thumbnail(s) into the archives in " + args[0]);
	}
}
