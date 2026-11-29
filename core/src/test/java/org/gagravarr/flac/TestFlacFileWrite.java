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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import junit.framework.TestCase;

import org.gagravarr.ogg.OggFile;
import org.gagravarr.ogg.OggPacket;
import org.gagravarr.ogg.OggPacketReader;

/**
 * Tests for writing and round-tripping with FlacOggFile and FLAC metadata blocks
 */
public class TestFlacFileWrite extends TestCase {
    private InputStream getTestOggFile() throws IOException {
        return this.getClass().getResourceAsStream("/testFLAC.oga");
    }

    public void testReadWrite() throws IOException {
        OggFile in = new OggFile(getTestOggFile());
        FlacOggFile flacIN = new FlacOggFile(in);

        int firstPacketSize = flacIN.getFirstPacket().getData().length;
        int tagsSize = flacIN.getTags().getData().length;

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlacOggFile flacOUT = new FlacOggFile(
                baos,
                flacIN.getInfo(),
                flacIN.getTags()
        );

        FlacAudioFrame frame;
        while ((frame = flacIN.getNextAudioPacket()) != null) {
            flacOUT.writeAudioData(frame);
        }

        flacIN.close();
        flacOUT.close();

        assertEquals(firstPacketSize, flacOUT.getFirstPacket().getData().length);
        assertEquals(tagsSize, flacOUT.getTags().getData().length);
    }

    public void testReadWriteRead() throws IOException {
        OggFile in = new OggFile(getTestOggFile());
        FlacOggFile flacOrig = new FlacOggFile(in);

        int origSid = flacOrig.getSid();
        int firstPacketSize = flacOrig.getFirstPacket().getData().length;
        int tagsSize = flacOrig.getTags().getData().length;
        byte[] origSignature = flacOrig.getInfo().getSignature().clone();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlacOggFile flacOUT = new FlacOggFile(
                baos,
                origSid,
                flacOrig.getInfo(),
                flacOrig.getTags()
        );

        FlacAudioFrame frame;
        byte[] origFrameData = null;
        while ((frame = flacOrig.getNextAudioPacket()) != null) {
            origFrameData = frame.getData().clone();
            flacOUT.writeAudioData(frame);
        }

        flacOrig.close();
        flacOUT.close();

        // Re-open the written Ogg FLAC stream
        FlacOggFile flacIN = new FlacOggFile(new OggFile(
                new ByteArrayInputStream(baos.toByteArray())
        ));

        assertEquals(origSid, flacIN.getSid());
        assertEquals(1, flacIN.getFirstPacket().getMajorVersion());
        assertEquals(0, flacIN.getFirstPacket().getMinorVersion());
        assertEquals("1.0", flacIN.getInfo().getVersionString());

        assertEquals(0x1000, flacIN.getInfo().getMinimumBlockSize());
        assertEquals(0x1000, flacIN.getInfo().getMaximumBlockSize());
        assertEquals(0x084e, flacIN.getInfo().getMinimumFrameSize());
        assertEquals(0x084e, flacIN.getInfo().getMaximumFrameSize());
        assertEquals(44100, flacIN.getInfo().getSampleRate());
        assertEquals(16, flacIN.getInfo().getBitsPerSample());
        assertEquals(2, flacIN.getInfo().getNumChannels());
        assertEquals(0x3c0, flacIN.getInfo().getNumberOfSamples());
        assertTrue(Arrays.equals(origSignature, flacIN.getInfo().getSignature()));

        assertEquals("Test Title", flacIN.getTags().getTitle());
        assertEquals("Test Artist", flacIN.getTags().getArtist());
        assertEquals("Test Album", flacIN.getTags().getAlbum());
        assertEquals(7, flacIN.getTags().getAllComments().size());

        // Check audio data survived intact
        FlacAudioFrame readFrame = flacIN.getNextAudioPacket();
        assertNotNull(readFrame);
        assertEquals(44100, readFrame.getSampleRate());
        assertEquals(960, readFrame.getBlockSize());
        assertEquals(16, readFrame.getBitsPerSample());
        assertEquals(2, readFrame.getNumChannels());
        assertTrue(Arrays.equals(origFrameData, readFrame.getData()));
        assertNull(flacIN.getNextAudioPacket());

        // Check packet sizes stayed consistent
        assertEquals(firstPacketSize, flacIN.getFirstPacket().getData().length);
        assertEquals(tagsSize, flacIN.getTags().getData().length);

        flacIN.close();

        // Verify RFC 9639 §10.1 Ogg packet/granule layout directly
        OggFile rawOgg = new OggFile(new ByteArrayInputStream(baos.toByteArray()));
        OggPacketReader rawReader = rawOgg.getPacketReader();
        OggPacket p0 = rawReader.getNextPacket();
        assertTrue(p0.isBeginningOfStream());
        assertEquals(51, p0.getData().length);
        assertEquals(0L, p0.getGranulePosition());

        OggPacket p1 = rawReader.getNextPacket();
        assertEquals(0L, p1.getGranulePosition());
        assertTrue((p1.getData()[0] & FlacMetadataBlock.MASK_LASTBLOCK) != 0);

        OggPacket p2 = rawReader.getNextPacket();
        assertNotNull(p2);
        assertTrue(p2.isEndOfStream());
        assertEquals(960L, p2.getGranulePosition());
        assertNull(rawReader.getNextPacket());
        rawOgg.close();
    }

    public void testWriteFromScratch() throws IOException {
        FlacOggInfo info = new FlacOggInfo();
        info.setMinimumBlockSize(4096);
        info.setMaximumBlockSize(4096);
        info.setMinimumFrameSize(128);
        info.setMaximumFrameSize(8192);
        info.setSampleRate(96000);
        info.setNumChannels(6);
        info.setBitsPerSample(24);
        // Test >32-bit sample count (36-bit field)
        long sampleCount = (3L << 32) + 0x12345678L;
        info.setNumberOfSamples(sampleCount);
        byte[] sig = new byte[16];
        for (int i = 0; i < 16; i++) {
            sig[i] = (byte)(i + 1);
        }
        info.setSignature(sig);

        FlacTags tags = new FlacTags();
        tags.setVendor("VorbisJava Test");
        tags.addComment("title", "Scratch Track");
        tags.addComment("artist", "Tester");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlacOggFile out = new FlacOggFile(baos, info, tags);
        out.getFirstPacket().setNumberOfHeaderBlocks(1);
        out.close();

        // Verify no invalid 0-byte audio EOS packet was emitted after the last metadata block
        OggFile rawOgg = new OggFile(new ByteArrayInputStream(baos.toByteArray()));
        OggPacketReader rawReader = rawOgg.getPacketReader();
        OggPacket p0 = rawReader.getNextPacket();
        assertTrue(p0.isBeginningOfStream());
        assertEquals(0L, p0.getGranulePosition());
        OggPacket p1 = rawReader.getNextPacket();
        assertTrue(p1.isEndOfStream());
        assertEquals(0L, p1.getGranulePosition());
        assertNull(rawReader.getNextPacket());
        rawOgg.close();

        FlacOggFile in = new FlacOggFile(new OggFile(
                new ByteArrayInputStream(baos.toByteArray())
        ));

        assertEquals(1, in.getFirstPacket().getMajorVersion());
        assertEquals(0, in.getFirstPacket().getMinorVersion());
        assertEquals(1, in.getFirstPacket().getNumberOfHeaderBlocks());

        assertEquals(4096, in.getInfo().getMinimumBlockSize());
        assertEquals(4096, in.getInfo().getMaximumBlockSize());
        assertEquals(128, in.getInfo().getMinimumFrameSize());
        assertEquals(8192, in.getInfo().getMaximumFrameSize());
        assertEquals(96000, in.getInfo().getSampleRate());
        assertEquals(6, in.getInfo().getNumChannels());
        assertEquals(24, in.getInfo().getBitsPerSample());
        assertEquals(sampleCount, in.getInfo().getNumberOfSamples());
        assertTrue(Arrays.equals(sig, in.getInfo().getSignature()));

        assertEquals("VorbisJava Test", in.getTags().getVendor());
        assertEquals("Scratch Track", in.getTags().getTitle());
        assertEquals("Tester", in.getTags().getArtist());
        assertNull(in.getNextAudioPacket());

        in.close();
    }

    public void testFirstPacketAndMetadataBlockRoundTrip() throws IOException {
        FlacFirstOggPacket first = new FlacFirstOggPacket();
        first.setMajorVersion(1);
        first.setMinorVersion(2);
        first.setNumberOfHeaderBlocks(3);
        first.getInfo().setSampleRate(48000);
        first.getInfo().setNumChannels(1);
        first.getInfo().setBitsPerSample(16);
        first.getInfo().setNumberOfSamples(48000);

        OggPacket pkt = first.write();
        assertTrue(FlacFirstOggPacket.isFlacSpecial(pkt));

        FlacFirstOggPacket parsed = new FlacFirstOggPacket(pkt);
        assertEquals(1, parsed.getMajorVersion());
        assertEquals(2, parsed.getMinorVersion());
        assertEquals(3, parsed.getNumberOfHeaderBlocks());
        assertEquals(48000, parsed.getInfo().getSampleRate());
        assertEquals(1, parsed.getInfo().getNumChannels());
        assertEquals(16, parsed.getInfo().getBitsPerSample());
        assertEquals(48000, parsed.getInfo().getNumberOfSamples());

        // FlacMetadataBlock round-trip for STREAMINFO and unhandled block
        byte[] infoBlockBytes = parsed.getInfo().getData();
        FlacMetadataBlock recreatedInfo = FlacMetadataBlock.create(new ByteArrayInputStream(infoBlockBytes));
        assertEquals(FlacInfo.class, recreatedInfo.getClass());
        assertEquals(48000, ((FlacInfo)recreatedInfo).getSampleRate());

        FlacUnhandledMetadataBlock padding = new FlacUnhandledMetadataBlock(
                (byte)(FlacMetadataBlock.PADDING | FlacMetadataBlock.MASK_LASTBLOCK),
                new byte[] { 0, 0, 0, 0, 0 }
        );
        byte[] padBytes = padding.getData();
        assertEquals(9, padBytes.length);
        FlacMetadataBlock recreatedPad = FlacMetadataBlock.create(new ByteArrayInputStream(padBytes));
        assertEquals(FlacMetadataBlock.PADDING, recreatedPad.getType());
        assertTrue(recreatedPad.isLastMetadataBlock());
    }

    public void testNativeReadWriteRead() throws IOException {
        FlacNativeFile orig = new FlacNativeFile(
                this.getClass().getResourceAsStream("/testFLAC.flac")
        );
        byte[] origSignature = orig.getInfo().getSignature().clone();
        FlacInfo info = orig.getInfo();
        info.setNumberOfSamples(0);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlacNativeFile out = new FlacNativeFile(baos, info, orig.getTags());
        FlacAudioFrame frame;
        byte[] origFrameData = null;
        while ((frame = orig.getNextAudioPacket()) != null) {
            origFrameData = frame.getData().clone();
            out.writeAudioData(frame);
        }
        orig.close();
        out.close();

        // Re-read the written native FLAC file
        FlacNativeFile in = new FlacNativeFile(new ByteArrayInputStream(baos.toByteArray()));
        assertEquals(0, in.getInfo().getNumberOfSamples());
        assertEquals(0.0, in.getInfo().getDurationSeconds(), 0.0);
        assertEquals(44100, in.getInfo().getSampleRate());
        assertEquals(16, in.getInfo().getBitsPerSample());
        assertEquals(2, in.getInfo().getNumChannels());
        assertTrue(Arrays.equals(origSignature, in.getInfo().getSignature()));
        assertEquals("Test Title", in.getTags().getTitle());
        assertEquals("Test Artist", in.getTags().getArtist());
        assertEquals(7, in.getTags().getAllComments().size());

        FlacAudioFrame readFrame = in.getNextAudioPacket();
        assertNotNull(readFrame);
        assertEquals(960, readFrame.getBlockSize());
        assertTrue(Arrays.equals(origFrameData, readFrame.getData()));
        assertNull(in.getNextAudioPacket());
        in.close();

        // Verify FlacAudioStatistics computes duration even with 0 samples in header
        FlacNativeFile statsIn = new FlacNativeFile(new ByteArrayInputStream(baos.toByteArray()));
        FlacAudioStatistics stats = new FlacAudioStatistics(statsIn);
        stats.calculate();
        assertEquals(0.02, stats.getDurationSeconds(), 0.005);
        assertEquals(1, stats.getAudioFramesCount());
        statsIn.close();
    }

    public void testNativeWriteStreamInfoOnly() throws IOException {
        FlacInfo info = new FlacInfo();
        info.setMinimumBlockSize(4096);
        info.setMaximumBlockSize(4096);
        info.setSampleRate(48000);
        info.setNumChannels(1);
        info.setBitsPerSample(16);
        info.setNumberOfSamples(0);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlacNativeFile out = new FlacNativeFile(baos, info, null);
        out.close();

        byte[] written = baos.toByteArray();
        // 4 bytes "fLaC" + 4 bytes STREAMINFO header + 34 bytes STREAMINFO
        assertEquals(42, written.length);
        assertTrue((written[4] & FlacMetadataBlock.MASK_LASTBLOCK) != 0);

        FlacNativeFile in = new FlacNativeFile(new ByteArrayInputStream(written));
        assertTrue(in.getInfo().isLastMetadataBlock());
        assertEquals(48000, in.getInfo().getSampleRate());
        assertEquals(1, in.getInfo().getNumChannels());
        assertEquals(16, in.getInfo().getBitsPerSample());
        assertEquals(0, in.getInfo().getNumberOfSamples());
        assertNull(in.getTags());
        assertNull(in.getNextAudioPacket());
        in.close();
    }
}
