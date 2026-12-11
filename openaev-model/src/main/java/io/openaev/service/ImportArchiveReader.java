package io.openaev.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * Reads the entries of an uploaded import archive within the configured limits: the bytes of one
 * entry, the bytes of all entries of the archive, and the number of entries.
 */
@Component
public class ImportArchiveReader {

  public static final String MAX_ENTRY_SIZE_KEY = "openaev.import.archive.max-entry-size";
  public static final String MAX_TOTAL_SIZE_KEY = "openaev.import.archive.max-total-size";
  public static final String MAX_ENTRIES_KEY = "openaev.import.archive.max-entries";

  private static final int BUFFER_SIZE = 8192;

  private final long maxEntryBytes;
  private final long maxTotalBytes;
  private final int maxEntries;

  public ImportArchiveReader(
      @Value("${" + MAX_ENTRY_SIZE_KEY + ":20MB}") DataSize maxEntrySize,
      @Value("${" + MAX_TOTAL_SIZE_KEY + ":100MB}") DataSize maxTotalSize,
      @Value("${" + MAX_ENTRIES_KEY + ":10000}") int maxEntries) {
    this.maxEntryBytes = maxEntrySize.toBytes();
    this.maxTotalBytes = maxTotalSize.toBytes();
    this.maxEntries = maxEntries;
  }

  /** Starts the read of one archive: its total size and its entry count start from zero. */
  public Budget newBudget() {
    return new Budget();
  }

  /** What one archive has read so far. */
  public final class Budget {

    private long totalBytes;
    private int entries;

    private Budget() {}

    /**
     * Reads one entry to its end.
     *
     * @throws IllegalArgumentException as soon as the entry, the archive or the entry count passes
     *     its limit; the rest of the entry is not read
     */
    public byte[] readEntry(InputStream entry) throws IOException {
      ByteArrayOutputStream content = new ByteArrayOutputStream();
      transfer(entry, content);
      return content.toByteArray();
    }

    /**
     * Reads one entry to its end and drops its content. Moving past an entry expands it as much as
     * reading it, so it counts against the same limits.
     *
     * @throws IllegalArgumentException as soon as the entry, the archive or the entry count passes
     *     its limit
     */
    public void skipEntry(InputStream entry) throws IOException {
      transfer(entry, OutputStream.nullOutputStream());
    }

    private void transfer(InputStream entry, OutputStream sink) throws IOException {
      entries++;
      if (entries > maxEntries) {
        throw new IllegalArgumentException(
            "The archive holds more than " + maxEntries + " entries");
      }
      byte[] buffer = new byte[BUFFER_SIZE];
      long entryBytes = 0;
      int read;
      while ((read = entry.read(buffer)) != -1) {
        entryBytes += read;
        totalBytes += read;
        if (entryBytes > maxEntryBytes) {
          throw new IllegalArgumentException(
              "An archive entry is larger than " + maxEntryBytes + " bytes");
        }
        if (totalBytes > maxTotalBytes) {
          throw new IllegalArgumentException(
              "The archive expands to more than " + maxTotalBytes + " bytes");
        }
        sink.write(buffer, 0, read);
      }
    }
  }
}
