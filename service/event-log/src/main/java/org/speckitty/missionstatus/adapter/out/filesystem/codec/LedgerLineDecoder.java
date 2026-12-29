package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * The one place the read service frames a ledger into lines. It turns raw ledger bytes into {@link LedgerLine} records, each read by the
 * rule both services read a line by ({@link StoredLine#read}: I-JSON, a stored row {@code {event_id, idempotency_key?, sent_at, activation_id?, row}}, compared as
 * JCS, a valid non-JCS line read), and classifies the unterminated tail. Which stored rows a ledger reads is the one fold's rule
 * ({@code LineDecoder}, F0), applied by {@code LedgerFold}. It has no file API: the filesystem adapter hands it bytes, and the in-memory
 * test source hands it raw lines, so both read a line the same way (plan section 13, E-13).
 *
 * <p>A physical line ends at a newline byte. The raw bytes of a line, the newline and any carriage return before it included, are what
 * the digest and the length describe. A line of nothing but spaces, tabs and a carriage return is blank. Bytes that are not UTF-8 make the
 * line unparseable. The unterminated tail is never a line.
 */
public final class LedgerLineDecoder {

  /** The decoded terminated lines of a ledger (or of a window of it) and the classification of what follows the last newline. */
  public record Decoded(List<LedgerLine> lines, TailClassification tail) {
    public Decoded {
      lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
      Objects.requireNonNull(tail, "tail");
    }
  }

  private static final byte NEWLINE = '\n';

  private LedgerLineDecoder() {}

  /** Decodes a whole ledger; the first line is line 1. */
  public static Decoded decode(byte[] ledger) {
    return decode(ledger, 1);
  }

  /** Decodes bytes that start at a line boundary; {@code firstLineNumber} is the 1-based number of their first line. */
  public static Decoded decode(byte[] bytes, long firstLineNumber) {
    requireLineNumber(firstLineNumber);
    List<LedgerLine> lines = new ArrayList<>();
    int start = 0;
    long number = firstLineNumber;
    for (int index = 0; index < bytes.length; index++) {
      if (bytes[index] == NEWLINE) {
        LedgerLine line = line(number, bytes, start, index + 1);
        lines.add(line);
        number++;
        start = index + 1;
      }
    }
    return new Decoded(lines, classifyTail(bytes, start));
  }

  /** Decodes one terminated line given with its newline. */
  public static LedgerLine decodeLine(long lineNumber, byte[] rawLineWithNewline) {
    requireLineNumber(lineNumber);
    int length = rawLineWithNewline.length;
    boolean oneTerminatedLine = length > 0 && rawLineWithNewline[length - 1] == NEWLINE;
    for (int index = 0; oneTerminatedLine && index < length - 1; index++) {
      oneTerminatedLine = rawLineWithNewline[index] != NEWLINE;
    }
    if (!oneTerminatedLine) {
      throw new IllegalArgumentException("a line is the bytes up to and including its single trailing newline");
    }
    return line(lineNumber, rawLineWithNewline, 0, length);
  }

  private static void requireLineNumber(long lineNumber) {
    if (lineNumber < 1) {
      throw new IllegalArgumentException("line numbers are 1-based");
    }
  }

  private static LedgerLine line(long number, byte[] bytes, int start, int endExclusive) {
    int length = endExclusive - start;
    StoredLine read = StoredLine.read(java.util.Arrays.copyOfRange(bytes, start, endExclusive - 1));
    return new LedgerLine(number, sha256Hex(bytes, start, length), length, read);
  }

  private static TailClassification classifyTail(byte[] bytes, int tailStart) {
    if (tailStart >= bytes.length) {
      return TailClassification.NONE;
    }
    try {
      String tail = strictUtf8(bytes, tailStart, bytes.length - tailStart);
      return tail.codePoints().allMatch(LedgerLineDecoder::whitespace) ? TailClassification.WHITESPACE : TailClassification.NON_WHITESPACE;
    } catch (CharacterCodingException notUtf8) {
      return TailClassification.NON_WHITESPACE;
    }
  }

  /** Whitespace as Python's {@code str.strip} reads it (the torn-tail rule the repair shares): Unicode white space, separators and NEL. */
  private static boolean whitespace(int c) {
    return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85;
  }

  private static String strictUtf8(byte[] bytes, int offset, int length) throws CharacterCodingException {
    return StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes, offset, length))
        .toString();
  }

  private static String sha256Hex(byte[] bytes, int offset, int length) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      digest.update(bytes, offset, length);
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException("SHA-256 is a required JDK algorithm", impossible);
    }
  }
}
