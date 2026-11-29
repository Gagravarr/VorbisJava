/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gagravarr.ogg;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import junit.framework.TestCase;

/**
 * Tests for our utils / helpers
 */
public class TestUtils extends TestCase {
    public void testBitsReaderSimple() throws IOException {
        BitsReader br = new BitsReader(new ByteArrayInputStream(
                new byte[] { (byte)0x80, (byte)0xc0, (byte)0xe0, (byte)0xf0,
                        (byte)0xf7, (byte)0xff, 7, 3, 1
        }));
        // 0x80 = 1000 0000
        assertEquals(1, br.read(1));
        assertEquals(0, br.read(1));
        assertEquals(0, br.read(1));
        assertEquals(0, br.read(1));
        assertEquals(0, br.read(4));
        // 0xc0 = 1100 0000
        assertEquals(1, br.read(1));
        assertEquals(1, br.read(1));
        assertEquals(0, br.read(1));
        assertEquals(0, br.read(4));
        assertEquals(0, br.read(1));
        // 0xe0 = 1110 0000
        assertEquals(3, br.read(2));
        assertEquals(1, br.read(1));
        assertEquals(0, br.read(1));
        assertEquals(0, br.read(4));
        // 0xf0 = 1111 0000
        assertEquals(3, br.read(2));
        assertEquals(3, br.read(2));
        assertEquals(0, br.read(4));
        // 0xf7 = 1111 0111
        assertEquals(7, br.read(3));
        assertEquals(5, br.read(3));
        assertEquals(3, br.read(2));
        // 0xff = 1111 1111
        assertEquals(255, br.read(8));
        // 7
        assertEquals(0, br.read(3));
        assertEquals(1, br.read(3));
        assertEquals(3, br.read(2));
        // 3
        assertEquals(0, br.read(1));
        assertEquals(1, br.read(6));
        assertEquals(1, br.read(1));
        // 1
        assertEquals(0, br.read(1));
        assertEquals(0, br.read(6));
        assertEquals(1, br.read(1));
    }

    public void testReadUE7() throws IOException {
       ByteArrayInputStream r = new ByteArrayInputStream(new byte[] {
             0, 1, 10, 127,
             // Continue into a 2nd byte
             (byte)0b11000010, (byte)0b10000000,
             (byte)0b11000010, (byte)0b10000001,
             (byte)0b11000011, (byte)0b10000000,
             // Continue into a 3rd byte
             (byte)0b11100010, (byte)0b10000000, (byte)0b10000000,
             // All 6 bytes
             (byte)0b11111110, (byte)0b10000000, (byte)0b10000000,
             (byte)0b10000000, (byte)0b10000000, (byte)0b10000000,
       });
       assertEquals(0, IOUtils.readUE7(r));
       assertEquals(1, IOUtils.readUE7(r));
       assertEquals(10, IOUtils.readUE7(r));
       assertEquals(127, IOUtils.readUE7(r));
       assertEquals(128, IOUtils.readUE7(r));
       assertEquals(129, IOUtils.readUE7(r));
       assertEquals(192, IOUtils.readUE7(r));
       assertEquals(8192, IOUtils.readUE7(r));
       assertEquals(-1, IOUtils.readUE7(r));

       // 4-byte, 5-byte, 6-byte, 7-byte sequences, plus broken continuation and EOF
       ByteArrayInputStream r2 = new ByteArrayInputStream(new byte[] {
             // 4 bytes (extraBytes = 3): value = 0x10000
             (byte)0b11110000, (byte)0b10010000, (byte)0b10000000, (byte)0b10000000,
             // 5 bytes (extraBytes = 4): value = 0x200000
             (byte)0b11111000, (byte)0b10001000, (byte)0b10000000, (byte)0b10000000, (byte)0b10000000,
             // 6 bytes (extraBytes = 5): value = 1
             (byte)0b11111100, (byte)0b10000000, (byte)0b10000000, (byte)0b10000000, (byte)0b10000000, (byte)0b10000001,
             // 7 bytes (extraBytes = 6): value = 0x1000000000L (all 6-bit continuation bytes: 1 << 30 = 0x40000000L)
             (byte)0b11111110, (byte)0b10000001, (byte)0b10000000, (byte)0b10000000, (byte)0b10000000, (byte)0b10000000, (byte)0b10000000,
             // Broken continuation byte (missing high bit) -> returns 0
             (byte)0b11000010, (byte)0b00000001,
             // Truncated continuation -> returns -1
             (byte)0b11000010
       });
       assertEquals(0x10000L, IOUtils.readUE7(r2));
       assertEquals(0x200000L, IOUtils.readUE7(r2));
       assertEquals(1L, IOUtils.readUE7(r2));
       assertEquals(1L << 30, IOUtils.readUE7(r2));
       assertEquals(0L, IOUtils.readUE7(r2));
       assertEquals(-1L, IOUtils.readUE7(r2));
       assertEquals(-1L, IOUtils.readUE7(r2));
    }

    public void testReadFully() throws IOException {
        byte[] src = new byte[] { 10, 20, 30, 40, 50, 60 };
        byte[] dst = new byte[6];
        IOUtils.readFully(new ByteArrayInputStream(src), dst);
        assertTrue(Arrays.equals(src, dst));

        // Partial-chunk InputStream that returns at most 2 bytes per read
        InputStream chunked = new ByteArrayInputStream(src) {
            @Override
            public int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(len, 2));
            }
        };
        byte[] dstOffset = new byte[8];
        IOUtils.readFully(chunked, dstOffset, 1, 6);
        assertEquals(0, dstOffset[0]);
        for (int i = 0; i < src.length; i++) {
            assertEquals(src[i], dstOffset[i + 1]);
        }
        assertEquals(0, dstOffset[7]);

        // EOF before requested length throws EOFException
        try {
            IOUtils.readFully(new ByteArrayInputStream(new byte[] { 1, 2 }), new byte[4]);
            fail("Expected EOFException on short stream");
        } catch (EOFException e) {
            // Expected
        }
    }

    public void testToIntAndFromInt() {
        for (int i = 0; i <= 255; i++) {
            byte b = IOUtils.fromInt(i);
            assertEquals(i, IOUtils.toInt(b));
        }
        assertEquals(0, IOUtils.toInt((byte)0));
        assertEquals(127, IOUtils.toInt((byte)127));
        assertEquals(128, IOUtils.toInt((byte)-128));
        assertEquals(255, IOUtils.toInt((byte)-1));

        try {
            IOUtils.fromInt(256);
            fail("Expected IllegalArgumentException for 256");
        } catch (IllegalArgumentException e) {
            // Expected
        }
        try {
            IOUtils.fromInt(1000);
            fail("Expected IllegalArgumentException for 1000");
        } catch (IllegalArgumentException e) {
            // Expected
        }
    }

    public void testReadOrEOF() throws IOException {
        ByteArrayInputStream inp = new ByteArrayInputStream(new byte[] { 0, 127, (byte)128, (byte)255 });
        assertEquals(0, IOUtils.readOrEOF(inp));
        assertEquals(127, IOUtils.readOrEOF(inp));
        assertEquals(128, IOUtils.readOrEOF(inp));
        assertEquals(255, IOUtils.readOrEOF(inp));
        try {
            IOUtils.readOrEOF(inp);
            fail("Expected EOFException at end of stream");
        } catch (EOFException e) {
            // Expected
        }
    }

    public void testLittleEndianInts() throws IOException {
        // 2-byte LE
        byte[] b2 = new byte[4];
        IOUtils.putInt2(b2, 0, 0x1234);
        IOUtils.putInt2(b2, 2, 0xABCD);
        assertEquals(0x34, b2[0] & 0xFF);
        assertEquals(0x12, b2[1] & 0xFF);
        assertEquals(0x1234, IOUtils.getInt2(b2));
        assertEquals(0xABCD, IOUtils.getInt2(b2, 2));
        assertEquals(0xFFFF, IOUtils.getInt(0xFF, 0xFF));

        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        IOUtils.writeInt2(out2, 0xFEDC);
        assertEquals(0xFEDC, IOUtils.getInt2(out2.toByteArray()));

        // 3-byte LE
        byte[] b3 = new byte[6];
        IOUtils.putInt3(b3, 0, 0x123456L);
        IOUtils.putInt3(b3, 3, 0xABCDEFL);
        assertEquals(0x56, b3[0] & 0xFF);
        assertEquals(0x34, b3[1] & 0xFF);
        assertEquals(0x12, b3[2] & 0xFF);
        assertEquals(0x123456L, IOUtils.getInt3(b3));
        assertEquals(0xABCDEFL, IOUtils.getInt3(b3, 3));

        ByteArrayOutputStream out3 = new ByteArrayOutputStream();
        IOUtils.writeInt3(out3, 0xFFFFFFL);
        assertEquals(0xFFFFFFL, IOUtils.getInt3(out3.toByteArray()));

        // 4-byte LE (signed 32-bit semantics preserved for OggPage CRC compatibility)
        byte[] b4 = new byte[8];
        IOUtils.putInt4(b4, 0, 0x12345678L);
        IOUtils.putInt4(b4, 4, 0x00000000L);
        assertEquals(0x78, b4[0] & 0xFF);
        assertEquals(0x12, b4[3] & 0xFF);
        assertEquals(0x12345678L, IOUtils.getInt4(b4));
        assertEquals(0L, IOUtils.getInt4(b4, 4));

        ByteArrayOutputStream out4 = new ByteArrayOutputStream();
        IOUtils.writeInt4(out4, 0x7FFFFFFFL);
        assertEquals(0x7FFFFFFFL, IOUtils.getInt4(out4.toByteArray()));

        // 5-byte LE
        byte[] b5 = new byte[10];
        IOUtils.putInt5(b5, 0, 0x0102030405L);
        IOUtils.putInt5(b5, 5, 0xF182030405L);
        assertEquals(0x05, b5[0] & 0xFF);
        assertEquals(0x01, b5[4] & 0xFF);
        assertEquals(0x0102030405L, IOUtils.getInt5(b5));
        assertEquals(0xF182030405L, IOUtils.getInt5(b5, 5));

        ByteArrayOutputStream out5 = new ByteArrayOutputStream();
        IOUtils.writeInt5(out5, 0xFFFFFFFFFFL);
        assertEquals(0xFFFFFFFFFFL, IOUtils.getInt5(out5.toByteArray()));

        // 8-byte LE
        byte[] b8 = new byte[16];
        IOUtils.putInt8(b8, 0, 0x0102030405060708L);
        IOUtils.putInt8(b8, 8, -1L);
        assertEquals(0x08, b8[0] & 0xFF);
        assertEquals(0x01, b8[7] & 0xFF);
        assertEquals(0x0102030405060708L, IOUtils.getInt8(b8));
        assertEquals(-1L, IOUtils.getInt8(b8, 8));

        // Verify high bit in byte 3 and non-0xFF byte 2 with all other bytes 0xFF
        ByteArrayOutputStream out8 = new ByteArrayOutputStream();
        IOUtils.writeInt8(out8, 0x0000000080000000L);
        assertEquals(0x0000000080000000L, IOUtils.getInt8(out8.toByteArray()));

        byte[] almostAllFF = new byte[] {
            (byte)0xFF, (byte)0xFF, (byte)0x00, (byte)0xFF,
            (byte)0xFF, (byte)0xFF, (byte)0xFF, (byte)0xFF
        };
        assertEquals(0xFFFFFFFFFF00FFFFL, IOUtils.getInt8(almostAllFF));
    }

    public void testBigEndianInts() throws IOException {
        // 2-byte BE
        byte[] b2 = new byte[4];
        IOUtils.putInt2BE(b2, 0, 0x1234);
        IOUtils.putInt2BE(b2, 2, 0xABCD);
        assertEquals(0x12, b2[0] & 0xFF);
        assertEquals(0x34, b2[1] & 0xFF);
        assertEquals(0x1234, IOUtils.getInt2BE(b2));
        assertEquals(0xABCD, IOUtils.getInt2BE(b2, 2));

        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        IOUtils.writeInt2BE(out2, 0xBEEF);
        assertEquals(0xBEEF, IOUtils.getInt2BE(out2.toByteArray()));

        // 3-byte BE
        byte[] b3 = new byte[6];
        IOUtils.putInt3BE(b3, 0, 0x123456L);
        IOUtils.putInt3BE(b3, 3, 0xFEDCBAL);
        assertEquals(0x12, b3[0] & 0xFF);
        assertEquals(0x34, b3[1] & 0xFF);
        assertEquals(0x56, b3[2] & 0xFF);
        assertEquals(0x123456L, IOUtils.getInt3BE(b3));
        assertEquals(0xFEDCBAL, IOUtils.getInt3BE(b3, 3));

        ByteArrayOutputStream out3 = new ByteArrayOutputStream();
        IOUtils.writeInt3BE(out3, 0xABCDEFL);
        assertEquals(0xABCDEFL, IOUtils.getInt3BE(out3.toByteArray()));

        // 4-byte BE (including values >= 2^31)
        byte[] b4 = new byte[8];
        IOUtils.putInt4BE(b4, 0, 0x12345678L);
        IOUtils.putInt4BE(b4, 4, 0x89ABCDEFL);
        assertEquals(0x12, b4[0] & 0xFF);
        assertEquals(0x78, b4[3] & 0xFF);
        assertEquals(0x12345678L, IOUtils.getInt4BE(b4));
        assertEquals(0x89ABCDEFL, IOUtils.getInt4BE(b4, 4));

        ByteArrayOutputStream out4 = new ByteArrayOutputStream();
        IOUtils.writeInt4BE(out4, 0xFFFFFFFFL);
        assertEquals(0xFFFFFFFFL, IOUtils.getInt4BE(out4.toByteArray()));
    }

    public void testUTF8AndStringHelpers() throws IOException {
        String ascii = "OggVorbis";
        String unicode = "Caf\u00e9 \u266b"; // multi-byte UTF-8: byte length > char length

        byte[] unicodeBytes = IOUtils.toUTF8Bytes(unicode);
        assertTrue(unicodeBytes.length > unicode.length());
        assertEquals(unicode, IOUtils.getUTF8(unicodeBytes, 0, unicodeBytes.length));

        byte[] buf = new byte[32];
        int written = IOUtils.putUTF8(buf, 5, unicode);
        assertEquals(unicodeBytes.length, written);
        assertEquals(unicode, IOUtils.getUTF8(buf, 5, written));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IOUtils.writeUTF8(out, ascii);
        assertEquals(ascii, IOUtils.getUTF8(out.toByteArray(), 0, out.size()));

        ByteArrayOutputStream outLen = new ByteArrayOutputStream();
        IOUtils.writeUTF8WithLength(outLen, unicode);
        byte[] withLen = outLen.toByteArray();
        assertEquals(4 + unicodeBytes.length, withLen.length);
        assertEquals(unicodeBytes.length, IOUtils.getInt4(withLen, 0));
        assertEquals(unicode, IOUtils.getUTF8(withLen, 4, unicodeBytes.length));

        // removeNullPadding
        assertEquals("plain", IOUtils.removeNullPadding("plain"));
        assertEquals("padded", IOUtils.removeNullPadding("padded\0\0\0"));
        assertEquals("cut", IOUtils.removeNullPadding("cut\0ignored"));
        assertEquals("", IOUtils.removeNullPadding("\0leading"));
        assertEquals("", IOUtils.removeNullPadding(""));
    }

    public void testByteRangeMatches() {
        byte[] within = new byte[] { 1, 2, 3, 4, 5, 6 };
        assertTrue(IOUtils.byteRangeMatches(new byte[] { 1, 2, 3 }, within, 0));
        assertTrue(IOUtils.byteRangeMatches(new byte[] { 3, 4, 5 }, within, 2));
        assertTrue(IOUtils.byteRangeMatches(new byte[] { 6 }, within, 5));
        assertTrue(IOUtils.byteRangeMatches(new byte[0], within, 3));

        assertFalse(IOUtils.byteRangeMatches(new byte[] { 9, 2, 3 }, within, 0));
        assertFalse(IOUtils.byteRangeMatches(new byte[] { 3, 9, 5 }, within, 2));
        assertFalse(IOUtils.byteRangeMatches(new byte[] { 3, 4, 9 }, within, 2));
    }
}
