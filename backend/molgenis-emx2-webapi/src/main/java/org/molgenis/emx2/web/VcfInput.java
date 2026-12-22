package org.molgenis.emx2.web;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import org.molgenis.emx2.MolgenisException;

/**
 * The lines of a VCF file that is plain, gzipped or bgzipped. Reading is a stream. {@link
 * #requireComplete()} refuses a file that was cut off.
 */
final class VcfInput implements AutoCloseable {

  static final String CUT_OFF = "The file is cut off: ";
  static final String GZIP_ENDING_MISSING = CUT_OFF + "its gzip ending is missing";
  private static final int GZIP_PEEK = 18;
  private static final int BGZF_EOF_LENGTH = 28;
  private static final byte[] BGZF_EOF = {
    0x1f,
    (byte) 0x8b,
    8,
    4,
    0,
    0,
    0,
    0,
    0,
    (byte) 0xff,
    6,
    0,
    'B',
    'C',
    2,
    0,
    0x1b,
    0,
    3,
    0,
    0,
    0,
    0,
    0,
    0,
    0,
    0,
    0
  };

  private final BufferedReader lines;
  private final BufferedInputStream encoded;
  private final Tail rawEnd;
  private final Tail decodedEnd;
  private final boolean gzipped;
  private final boolean bgzipped;

  private VcfInput(
      BufferedReader lines,
      BufferedInputStream encoded,
      Tail rawEnd,
      Tail decodedEnd,
      boolean gzipped,
      boolean bgzipped) {
    this.lines = lines;
    this.encoded = encoded;
    this.rawEnd = rawEnd;
    this.decodedEnd = decodedEnd;
    this.gzipped = gzipped;
    this.bgzipped = bgzipped;
  }

  static VcfInput open(InputStream body) throws IOException {
    Tail rawEnd = new Tail(body, BGZF_EOF_LENGTH);
    BufferedInputStream encoded = new BufferedInputStream(rawEnd, 1 << 16);
    encoded.mark(GZIP_PEEK);
    byte[] start = encoded.readNBytes(GZIP_PEEK);
    encoded.reset();
    boolean gzipped = start.length >= 2 && start[0] == 0x1f && start[1] == (byte) 0x8b;
    boolean bgzipped =
        gzipped
            && start.length == GZIP_PEEK
            && (start[3] & 4) != 0
            && start[12] == 'B'
            && start[13] == 'C';
    Tail decodedEnd = new Tail(gzipped ? new GZIPInputStream(encoded, 1 << 16) : encoded, 1);
    BufferedReader lines =
        new BufferedReader(new InputStreamReader(decodedEnd, StandardCharsets.UTF_8), 1 << 16);
    return new VcfInput(lines, encoded, rawEnd, decodedEnd, gzipped, bgzipped);
  }

  /** The next line without its end, or null at the end of the file. */
  String readLine() throws IOException {
    return lines.readLine();
  }

  /**
   * Call at the end of the file: refuses a bgzip file without its ending, and a plain file without
   * its last newline.
   */
  void requireComplete() throws IOException {
    decodedEnd.transferTo(OutputStream.nullOutputStream());
    encoded.transferTo(OutputStream.nullOutputStream());
    if (bgzipped && !Arrays.equals(rawEnd.last(), BGZF_EOF)) {
      throw new MolgenisException(CUT_OFF + "the bgzip ending is missing");
    }
    if (decodedEnd.count() == 0) {
      throw new MolgenisException("The file is empty");
    }
    if (!gzipped && decodedEnd.last()[0] != '\n') {
      throw new MolgenisException(CUT_OFF + "its last line has no end");
    }
  }

  @Override
  public void close() throws IOException {
    lines.close();
  }

  private static final class Tail extends FilterInputStream {
    private final byte[] ring;
    private long count;

    Tail(InputStream in, int size) {
      super(in);
      this.ring = new byte[size];
    }

    @Override
    public int read() throws IOException {
      int next = super.read();
      if (next >= 0) {
        push((byte) next);
      }
      return next;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      int read = super.read(buffer, offset, length);
      for (int i = 0; i < read; i++) {
        push(buffer[offset + i]);
      }
      return read;
    }

    private void push(byte next) {
      ring[(int) (count % ring.length)] = next;
      count++;
    }

    long count() {
      return count;
    }

    byte[] last() {
      byte[] result = new byte[ring.length];
      for (int i = 0; i < ring.length; i++) {
        result[i] = ring[(int) ((count + i) % ring.length)];
      }
      return result;
    }
  }
}
