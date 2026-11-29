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
package org.gagravarr.flac;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

import junit.framework.TestCase;

import org.gagravarr.ogg.IOUtils;
import org.gagravarr.ogg.OggFile;
import org.gagravarr.ogg.OggPacket;
import org.gagravarr.ogg.OggPacketReader;

public class TestFlacComments extends TestCase {
    private InputStream getTestOggFile() throws IOException {
        return this.getClass().getResourceAsStream("/testFLAC.oga");
    }
    private InputStream getTestFlacFile() throws IOException {
        return this.getClass().getResourceAsStream("/testFLAC.flac");
    }

    public void testReadOgg() throws IOException {
        // Try low level
        OggFile ogg = new OggFile(getTestOggFile());
        OggPacketReader r = ogg.getPacketReader();

        // Should be in the 2nd packet
        r.getNextPacket();
        FlacTags tags = new FlacTags(r.getNextPacket());
        doTestComments(tags);

        // Tidy up
        ogg.close();


        // Now direct from the file
        ogg = new OggFile(getTestOggFile());
        FlacOggFile flac = new FlacOggFile(ogg);
        doTestComments(flac.getTags());

        // Tidy up
        flac.close();
        ogg.close();
    }
    public void testReadFlac() throws IOException {
        FlacNativeFile flac = new FlacNativeFile(getTestFlacFile());
        doTestComments(flac.getTags());
        flac.close();
    }

    private void doTestComments(FlacTags tags) {
        assertEquals("reference libFLAC 1.2.1 20070917", tags.getVendor());

        assertEquals(7, tags.getAllComments().size());

        assertEquals("Test Title", tags.getTitle());
        assertEquals(1, tags.getComments("TiTlE").size());
        assertEquals("Test Title", tags.getComments("tItLe").get(0));

        assertEquals("Test Artist", tags.getArtist());
        assertEquals(1, tags.getComments("ArTiSt").size());
        assertEquals("Test Artist", tags.getComments("aRTiST").get(0));

        assertEquals("Test Genre", tags.getGenre());
        assertEquals(1, tags.getComments("GEnRE").size());
        assertEquals("Test Genre", tags.getComments("genRE").get(0));

        assertEquals("Test Album", tags.getAlbum());
        assertEquals(1, tags.getComments("alBUm").size());
        assertEquals("Test Album", tags.getComments("ALbUM").get(0));

        assertEquals(1, tags.getComments("DAte").size());
        assertEquals("2010-01-26", tags.getComments("dAtE").get(0));

        assertEquals(2, tags.getComments("COmmENT").size());
        assertEquals("Test Comment", tags.getComments("COMMent").get(0));
        assertEquals("Another Test Comment", tags.getComments("COMMent").get(1));
    }

    public void testModify() throws IOException {
        FlacTags tags = new FlacTags();

        assertEquals(0, tags.getComments("a").size());
        assertEquals(0, tags.getAllComments().size());
        assertNull(tags.getAlbum());

        tags.addComment("a", "1");
        tags.addComment("A", "2");
        assertEquals(2, tags.getComments("A").size());
        assertEquals("1", tags.getComments("a").get(0));
        assertEquals("2", tags.getComments("a").get(1));

        tags.setComments("a", new ArrayList<String>());
        assertEquals(0, tags.getComments("a").size());
        tags.addComment("tracknumber", "07");
        assertEquals("07", tags.getTrackNumber());
        assertEquals(7, tags.getTrackNumberNumeric());

        tags.removeComments("A");
        tags.removeAllComments();
        assertEquals(0, tags.getAllComments().size());
        assertEquals(-1, tags.getTrackNumberNumeric());
    }

    public void testWrite() throws IOException {
        FlacTags tags = new FlacTags();
        tags.setVendor("A1");
        tags.addComment("b", "c2a");
        tags.addComment("B", "c2b");
        tags.addComment("1", "c1");

        OggPacket p = tags.write();
        byte[] data = p.getData();
        // 4 byte FLAC metadata header + (4+2) vendor + 4 count + (4+4) + (4+5) + (4+5)
        int expectedLength = 4 + 6 + 4 + 8 + 9 + 9;
        assertEquals(expectedLength, data.length);
        assertEquals(FlacMetadataBlock.VORBIS_COMMENT, data[0]);
        assertEquals(expectedLength - 4, IOUtils.getInt3BE(data, 1));

        // Round-trip via OggPacket
        FlacTags parsed = new FlacTags(new OggPacket(data));
        assertEquals("A1", parsed.getVendor());
        assertEquals(1, parsed.getComments("1").size());
        assertEquals("c1", parsed.getComments("1").get(0));
        assertEquals(2, parsed.getComments("b").size());
        assertEquals("c2a", parsed.getComments("b").get(0));
        assertEquals("c2b", parsed.getComments("b").get(1));

        // Round-trip via FlacMetadataBlock.create (with LASTBLOCK flag set)
        byte[] lastBlockData = data.clone();
        lastBlockData[0] = (byte)(lastBlockData[0] | FlacMetadataBlock.MASK_LASTBLOCK);
        FlacMetadataBlock block = FlacMetadataBlock.create(new ByteArrayInputStream(lastBlockData));
        assertTrue(block.isLastMetadataBlock());
        assertEquals(FlacMetadataBlock.VORBIS_COMMENT, block.getType());
        assertEquals(expectedLength - 4, IOUtils.getInt3BE(block.getData(), 1));
        assertTrue((block.getData()[0] & FlacMetadataBlock.MASK_LASTBLOCK) != 0);
        FlacTags fromMeta = ((FlacTags.FlacTagsAsMetadata)block).getTags();
        assertEquals("A1", fromMeta.getVendor());
        assertEquals("c1", fromMeta.getComments("1").get(0));

        // Invalid block type should throw IllegalArgumentException
        byte[] invalid = data.clone();
        invalid[0] = FlacMetadataBlock.PADDING;
        try {
            new FlacTags(new OggPacket(invalid));
            fail("Expected IllegalArgumentException for non-comment block type");
        } catch (IllegalArgumentException e) {
            // Expected
        }
    }
}
