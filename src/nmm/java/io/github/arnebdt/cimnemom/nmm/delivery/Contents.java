package io.github.arnebdt.cimnemom.nmm.delivery;

import com.github.luben.zstd.ZstdCompressCtx;
import com.github.luben.zstd.ZstdDecompressCtx;
import com.github.luben.zstd.ZstdDictContentType;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The bytes of the original files in the database.
 *
 * <p>Each file has blocks of 4 MB. Zstandard compresses each block alone, and its dictionary contains the same place in the base and one block before
 * and after it. Thus many threads can work on one file, and the memory does not depend on the size of the file.
 */
// [impl->dsn~archive-contents~1]
final class Contents {

    /** The size of a block. A content records it, thus a later version can use a different size. */
    static final int BLOCK = 4 << 20;
    /** The number of blocks of the base in a dictionary. */
    static final int PARTS = 3;
    /** A smaller level does not find the equal parts in a dictionary of this size. */
    private static final int LEVEL = 9;

    /**
     * A complete file.
     *
     * @param base   the content with the dictionaries, or null. A base has no base.
     * @param size   the number of the original bytes
     */
    record Content(long id, Long base, int blockSize, byte[] hash, long size) {
        int blocks() {
            return (int) Math.max(1, (size + blockSize - 1) / blockSize);
        }

        /** The number of the original bytes in one block. */
        int size(int number) {
            return (int) Math.min(blockSize, size - (long) number * blockSize);
        }
    }

    private static final String COLUMNS = "SELECT c.id, c.base, c.block_size, c.hash, c.size FROM delivered_content c ";

    private final Database database;

    Contents(Database database) {
        this.database = database;
    }

    private static final Sql.Reader<Content> READER = row -> new Content(row.getLong("id"), row.getObject("base", Long.class), row.getInt("block_size"), row.getBytes("hash"),
            row.getLong("size"));

    static Optional<Content> find(Connection connection, long id) throws SQLException {
        return Sql.query(connection, COLUMNS + "WHERE c.id = ? AND c.hash IS NOT NULL", READER, id).stream().findFirst();
    }

    static Optional<Content> find(Connection connection, long archive, byte[] hash) throws SQLException {
        return Sql.query(connection, COLUMNS + "WHERE c.archive = ? AND c.hash = ?", READER, archive, hash).stream().findFirst();
    }

    Optional<Content> find(long id) {
        return database.read(connection -> find(connection, id));
    }

    /** The first content that the archive received with this identifier. */
    Optional<Content> known(long archive, String identifier) {
        return database.read(connection -> Sql.query(connection, COLUMNS + "JOIN delivered_model m ON m.content = c.id WHERE m.archive = ? AND m.identifier = ? "
                + "AND c.block_size = ? ORDER BY m.id LIMIT 1", READER, archive, identifier, BLOCK)).stream().findFirst();
    }

    /**
     * The newest base for a file of this series, if it is still useful.
     *
     * @param largest the size of a difference in percent of a complete file. After a larger one, the base is not useful any more.
     */
    Optional<Content> base(long archive, String series, Duration age, int largest) {
        return database.read(connection -> Sql.query(connection, COLUMNS + """
                LEFT JOIN LATERAL (SELECT d.size, d.stored FROM delivered_content d WHERE d.base = c.id AND d.hash IS NOT NULL ORDER BY d.id DESC LIMIT 1) d ON true
                WHERE c.id = (SELECT max(n.id) FROM delivered_content n WHERE n.archive = ? AND n.series = ? AND n.base IS NULL AND n.hash IS NOT NULL)
                  AND c.block_size = ? AND c.created > ? AND (d.size IS NULL OR d.stored::float8 * c.size * 100 <= ? * c.stored * d.size)""", READER,
                archive, series, BLOCK, Instant.now().minus(age), (double) largest)).stream().findFirst();
    }

    /** Make a content without a hash. Nothing refers to it before {@link #complete}. */
    long start(long archive, long run, String series, Content base) {
        return database.write(connection -> Sql.query(connection, "INSERT INTO delivered_content (archive, run, series, base, block_size, created) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
                row -> row.getLong(1), archive, run, series, base == null ? null : base.id(), BLOCK, Instant.now())).getFirst();
    }

    static void complete(Connection connection, long id, byte[] hash, long size, long stored) throws SQLException {
        Sql.update(connection, "UPDATE delivered_content SET hash = ?, size = ?, stored = ? WHERE id = ?", hash, size, stored, id);
    }

    void delete(long id) {
        database.write(connection -> Sql.update(connection, "DELETE FROM delivered_content WHERE id = ?", id));
    }

    /**
     * Compress and store one block.
     *
     * @return the number of the stored bytes
     */
    int write(long content, Content base, int number, byte[] block) {
        byte[] data;
        try (var zstd = new ZstdCompressCtx()) {
            zstd.setLevel(LEVEL).setChecksum(true);
            if (base != null) {
                zstd.loadDict(dictionary(base, number), ZstdDictContentType.RAW_CONTENT);
            }
            data = zstd.compress(block);
        }
        var hash = BlockStream.sha256().digest(block);
        database.write(connection -> Sql.update(connection, "INSERT INTO delivered_block (content, number, hash, data) VALUES (?, ?, ?, ?)", content, number, hash, data));
        return data.length;
    }

    /** The hashes of the original bytes of all blocks. */
    List<byte[]> hashes(Content content) {
        return database.read(connection -> Sql.query(connection, "SELECT hash FROM delivered_block WHERE content = ? ORDER BY number", row -> row.getBytes(1), content.id()));
    }

    /** The memory for the work on one block: the block itself and its dictionary. */
    static int memory(int bytes, Content base) {
        return base == null ? bytes : bytes + (int) Math.min((long) PARTS * BLOCK, base.size());
    }

    private byte[] dictionary(Content base, int number) {
        int first = Math.max(0, Math.min(number - 1, base.blocks() - PARTS));
        var parts = compressed(base, first, PARTS);
        int size = 0;
        for (int i = 0; i < parts.size(); i++) {
            size += base.size(first + i);
        }
        var dictionary = new byte[size];
        int position = 0;
        try (var zstd = new ZstdDecompressCtx()) {
            for (int i = 0; i < parts.size(); i++) {
                int part = base.size(first + i);
                require(zstd.decompressByteArray(dictionary, position, part, parts.get(i), 0, parts.get(i).length), part);
                position += part;
            }
        }
        return dictionary;
    }

    private List<byte[]> compressed(Content content, int first, int count) {
        var parts = database.read(connection -> Sql.query(connection, "SELECT data FROM delivered_block WHERE content = ? AND number >= ? AND number < ? ORDER BY number",
                row -> row.getBytes(1), content.id(), first, first + count));
        if (parts.size() != Math.min(count, content.blocks() - first)) {
            // Somebody deleted the file at the same time.
            throw new IllegalStateException("The content " + content.id() + " has no block " + first);
        }
        return parts;
    }

    private static void require(int bytes, int expected) {
        if (bytes != expected) {
            throw new IllegalStateException("A block has " + bytes + " bytes in place of " + expected);
        }
    }

    /** The original bytes of one block. Zstandard also compares its checksum. */
    byte[] read(Content content, Content base, int number) {
        var data = compressed(content, number, 1).getFirst();
        try (var zstd = new ZstdDecompressCtx()) {
            if (base != null) {
                zstd.loadDict(dictionary(base, number), ZstdDictContentType.RAW_CONTENT);
            }
            var block = zstd.decompress(data, content.size(number));
            require(block.length, content.size(number));
            return block;
        }
    }
}
