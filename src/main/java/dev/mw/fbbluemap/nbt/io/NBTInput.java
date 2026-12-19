package dev.mw.fbbluemap.nbt.io;

import dev.mw.fbbluemap.nbt.tag.Tag;
import java.io.IOException;

public interface NBTInput {

	NamedTag readTag(int maxDepth) throws IOException;

	Tag<?> readRawTag(int maxDepth) throws IOException;
}
