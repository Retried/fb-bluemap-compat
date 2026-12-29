package dev.mw.fbbluemap.util;

import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/** Reads Minecraft's region files (blocks in region/, entities in entities/), read only, chunk by chunk */
public final class RegionFiles
{
    public interface ChunkVisitor
    {
        /**
         * @param index the chunk's place in the region: x + 32 * z
         * @param data  the chunk's NBT, uncompressed
         * @return Whether to go on with the next chunk
         */
        boolean visit(int index, byte[] data);
    }

    /**
     * Hands every chunk of the file to the visitor. The server may be writing the file meanwhile: a chunk that
     * can't be read is skipped.
     */
    public static void forEachChunk(Path file, int regionX, int regionZ, ChunkVisitor visitor) throws IOException
    {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ))
        {
            long size = channel.size();
            if (size < 8192)
            {
                return;
            }
            ByteBuffer header = ByteBuffer.allocate(4096);
            readFully(channel, header, 0);
            for (int i = 0; i < 1024; i++)
            {
                int location = header.getInt(i * 4);
                long offset = (location >>> 8) * 4096L;
                int sectors = location & 0xFF;
                if (offset < 8192 || sectors == 0 || offset + 5 > size)
                {
                    continue;
                }
                ByteBuffer chunkHeader = ByteBuffer.allocate(5);
                readFully(channel, chunkHeader, offset);
                int length = chunkHeader.getInt(0);
                int compression = chunkHeader.get(4);

                byte[] compressed;
                if ((compression & 0x80) != 0)
                {
                    // Too big for the region file: in its own file next to it
                    int chunkX = regionX * 32 + (i & 31);
                    int chunkZ = regionZ * 32 + (i >> 5);
                    Path external = file.resolveSibling("c." + chunkX + "." + chunkZ + ".mcc");
                    if (!Files.isRegularFile(external))
                    {
                        continue;
                    }
                    compressed = Files.readAllBytes(external);
                }
                else
                {
                    if (length <= 1 || length > sectors * 4096 || offset + 4 + length > size)
                    {
                        continue;
                    }
                    ByteBuffer data = ByteBuffer.allocate(length - 1);
                    readFully(channel, data, offset + 5);
                    compressed = data.array();
                }

                byte[] data;
                try (InputStream in = decompress(compression & 0x7F, compressed))
                {
                    if (in == null)
                    {
                        continue;
                    }
                    data = in.readAllBytes();
                }
                catch (IOException e)
                {
                    // Being written right now, or broken: skip the chunk
                    continue;
                }
                if (!visitor.visit(i, data))
                {
                    return;
                }
            }
        }
    }

    @Nullable
    private static InputStream decompress(int compression, byte[] data) throws IOException
    {
        return switch (compression)
        {
            case 1 -> new GZIPInputStream(new ByteArrayInputStream(data));
            case 2 -> new InflaterInputStream(new ByteArrayInputStream(data));
            case 3 -> new ByteArrayInputStream(data);
            default -> null;
        };
    }

    private static void readFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException
    {
        while (buffer.hasRemaining())
        {
            int read = channel.read(buffer, position + buffer.position());
            if (read < 0)
            {
                throw new IOException("Unexpected end of file");
            }
        }
        buffer.flip();
    }

    public static boolean contains(byte[] data, byte[] needle)
    {
        outer:
        for (int i = 0, last = data.length - needle.length; i <= last; i++)
        {
            for (int j = 0; j < needle.length; j++)
            {
                if (data[i + j] != needle[j])
                {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /**
     * Looks for any of the ids ("namespace:name") as a whole, in one pass however many there are. In the NBT a text
     * follows its length (two bytes): below 45 that's no character an id can have, longer ids may be missed.
     */
    public static boolean containsId(byte[] data, Set<String> ids)
    {
        if (ids.isEmpty())
        {
            return false;
        }
        for (int i = 0; i < data.length; i++)
        {
            if (data[i] != ':')
            {
                continue;
            }
            int start = i;
            while (start > 0 && isIdCharacter(data[start - 1]))
            {
                start--;
            }
            int end = i + 1;
            while (end < data.length && isIdCharacter(data[end]))
            {
                end++;
            }
            if (ids.contains(new String(data, start, end - start, StandardCharsets.US_ASCII)))
            {
                return true;
            }
            i = end - 1;
        }
        return false;
    }

    private static boolean isIdCharacter(byte b)
    {
        return b >= 'a' && b <= 'z' || b >= '0' && b <= '9' || b == '_' || b == '-' || b == '.' || b == '/';
    }

    private RegionFiles() { }
}
