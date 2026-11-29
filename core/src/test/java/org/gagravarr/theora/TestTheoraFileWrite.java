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
package org.gagravarr.theora;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import junit.framework.TestCase;

import org.gagravarr.ogg.OggFile;
import org.gagravarr.ogg.OggPacket;
import org.gagravarr.ogg.OggPacketReader;
import org.gagravarr.ogg.OggStreamAudioData;
import org.gagravarr.ogg.OggStreamAudioVisualData;
import org.gagravarr.ogg.OggStreamIdentifier;
import org.gagravarr.ogg.audio.OggAudioHeaders;
import org.gagravarr.skeleton.SkeletonPacketFactory;

/**
 * Tests for writing and round-tripping Theora packets and files
 */
public class TestTheoraFileWrite extends TestCase {
    private InputStream getTestTheoraFile() throws IOException {
        return this.getClass().getResourceAsStream("/testTheora.ogg");
    }
    private InputStream getTestTheoraVorbisSkeletonFile() throws IOException {
        return this.getClass().getResourceAsStream("/testTheoraVORBISSkeleton.ogg");
    }

    public void testTheoraInfoRoundTrip() {
        TheoraInfo info = new TheoraInfo();
        info.setFrameWidthMB(40);
        info.setFrameHeightMB(30);
        info.setPictureRegionWidth(620);
        info.setPictureRegionHeight(320);
        info.setPictureRegionXOffset(12);
        info.setPictureRegionYOffset(140); // >= 128 to verify unsigned byte handling; 140+320 <= 480
        info.setFrameRateNumerator(30000);
        info.setFrameRateDenominator(1001);
        info.setPixelAspectNumerator(1);
        info.setPixelAspectDenomerator(1);
        info.setColourSpace(2);
        info.setNominalBitrate(500000);
        info.setQualityHint(48);
        info.setKeyFrameNumberGranuleShift(6);
        info.setPixelFormat(3);

        OggPacket pkt = info.write();
        assertEquals(42, pkt.getData().length);
        assertTrue(TheoraPacketFactory.isTheoraSpecial(pkt));

        TheoraInfo parsed = new TheoraInfo(pkt);
        assertEquals("3.2.1", parsed.getVersion());
        assertEquals(40, parsed.getFrameWidthMB());
        assertEquals(30, parsed.getFrameHeightMB());
        assertEquals(640, parsed.getFrameWidth());
        assertEquals(480, parsed.getFrameHeight());
        assertEquals(620, parsed.getPictureRegionWidth());
        assertEquals(320, parsed.getPictureRegionHeight());
        assertEquals(12, parsed.getPictureRegionXOffset());
        assertEquals(140, parsed.getPictureRegionYOffset());
        assertEquals(30000, parsed.getFrameRateNumerator());
        assertEquals(1001, parsed.getFrameRateDenominator());
        assertEquals(1, parsed.getPixelAspectNumerator());
        assertEquals(1, parsed.getPixelAspectDenomerator());
        assertEquals(2, parsed.getColourSpace());
        assertEquals(500000, parsed.getNominalBitrate());
        assertEquals(48, parsed.getQualityHint());
        assertEquals(6, parsed.getKeyFrameNumberGranuleShift());
        assertEquals(3, parsed.getPixelFormat());
    }

    public void testTheoraCommentsWriteAndRoundTrip() {
        TheoraComments comments = new TheoraComments();
        comments.setVendor("VorbisJava Theora Test");
        comments.addComment("title", "Test Video");
        comments.addComment("artist", "Director");
        comments.addComment("comment", "Line 1");
        comments.addComment("comment", "Line 2");

        OggPacket pkt = comments.write();
        assertEquals((byte)TheoraPacket.TYPE_COMMENTS, pkt.getData()[0]);
        assertTrue(TheoraPacketFactory.isTheoraSpecial(pkt));

        TheoraComments parsed = new TheoraComments(pkt);
        assertEquals("VorbisJava Theora Test", parsed.getVendor());
        assertEquals("Test Video", parsed.getTitle());
        assertEquals("Director", parsed.getArtist());
        assertEquals(2, parsed.getComments("comment").size());
        assertEquals("Line 1", parsed.getComments("comment").get(0));
        assertEquals("Line 2", parsed.getComments("comment").get(1));

        // Theora I §6.3 has no trailing framing bit; trailing zero padding must still parse
        byte[] padded = Arrays.copyOf(pkt.getData(), pkt.getData().length + 4);
        TheoraComments parsedPadded = new TheoraComments(new OggPacket(padded));
        assertEquals("VorbisJava Theora Test", parsedPadded.getVendor());
        assertEquals("Test Video", parsedPadded.getTitle());

        // Invalid packet type rejected
        byte[] bad = pkt.getData().clone();
        bad[0] = (byte)TheoraPacket.TYPE_IDENTIFICATION;
        try {
            new TheoraComments(new OggPacket(bad));
            fail("Expected IllegalArgumentException for wrong packet type");
        } catch (IllegalArgumentException e) {
            // Expected
        }
    }

    public void testReadWrite() throws IOException {
        TheoraFile tfIN = new TheoraFile(new OggFile(getTestTheoraFile()));

        int infoSize = tfIN.getInfo().getData().length;
        int commentsSize = tfIN.getComments().getData().length;
        int setupSize = tfIN.getSetup().getData().length;

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TheoraFile tfOUT = new TheoraFile(
                baos,
                tfIN.getInfo(),
                tfIN.getComments(),
                tfIN.getSetup()
        );

        OggStreamAudioVisualData avd;
        while ((avd = tfIN.getNextAudioVisualPacket()) != null) {
            tfOUT.writeVideoData((TheoraVideoData)avd);
        }

        tfIN.close();
        tfOUT.close();

        assertEquals(infoSize, tfOUT.getInfo().getData().length);
        assertEquals(commentsSize, tfOUT.getComments().getData().length);
        assertEquals(setupSize, tfOUT.getSetup().getData().length);
    }

    public void testReadWriteRead() throws IOException {
        TheoraFile tfOrig = new TheoraFile(new OggFile(getTestTheoraFile()));

        int origSid = tfOrig.getSid();
        int infoSize = tfOrig.getInfo().getData().length;
        int commentsSize = tfOrig.getComments().getData().length;
        int setupSize = tfOrig.getSetup().getData().length;

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TheoraFile tfOUT = new TheoraFile(
                baos,
                origSid,
                tfOrig.getInfo(),
                tfOrig.getComments(),
                tfOrig.getSetup()
        );

        int origVideoCount = 0;
        byte[] firstFrameData = null;
        OggStreamAudioVisualData avd;
        while ((avd = tfOrig.getNextAudioVisualPacket()) != null) {
            if (origVideoCount == 0) {
                firstFrameData = avd.getData().clone();
            }
            origVideoCount++;
            tfOUT.writeVideoData((TheoraVideoData)avd);
        }

        tfOrig.close();
        tfOUT.close();
        assertTrue(origVideoCount > 0);

        // Re-open the written file
        TheoraFile tfIN = new TheoraFile(new OggFile(
                new ByteArrayInputStream(baos.toByteArray())
        ));

        assertEquals(origSid, tfIN.getSid());
        assertEquals("3.2.0", tfIN.getInfo().getVersion());
        assertEquals(20, tfIN.getInfo().getFrameWidthMB());
        assertEquals(15, tfIN.getInfo().getFrameHeightMB());
        assertEquals(320, tfIN.getInfo().getFrameWidth());
        assertEquals(240, tfIN.getInfo().getFrameHeight());
        assertEquals(44, tfIN.getInfo().getQualityHint());
        assertEquals(6, tfIN.getInfo().getKeyFrameNumberGranuleShift());

        assertEquals("Xiph.Org libTheora I 20040317 3 2 0", tfIN.getComments().getVendor());
        assertEquals(0, tfIN.getComments().getAllComments().size());

        assertEquals(infoSize, tfIN.getInfo().getData().length);
        assertEquals(commentsSize, tfIN.getComments().getData().length);
        assertEquals(setupSize, tfIN.getSetup().getData().length);

        int readVideoCount = 0;
        while ((avd = tfIN.getNextAudioVisualPacket()) != null) {
            assertTrue(avd instanceof TheoraVideoData);
            if (readVideoCount == 0) {
                assertTrue(Arrays.equals(firstFrameData, avd.getData()));
            }
            readVideoCount++;
        }
        assertEquals(origVideoCount, readVideoCount);

        tfIN.close();
    }

    public void testReadWriteReadWithSoundtrackAndSkeleton() throws IOException {
        TheoraFile tfOrig = new TheoraFile(new OggFile(getTestTheoraVorbisSkeletonFile()));
        assertEquals(1, tfOrig.getSoundtracks().size());
        OggAudioHeaders origAudio = tfOrig.getSoundtracks().iterator().next();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TheoraFile tfOUT = new TheoraFile(
                baos,
                tfOrig.getSid(),
                tfOrig.getInfo(),
                tfOrig.getComments(),
                tfOrig.getSetup()
        );
        tfOUT.ensureSkeleton();
        int audioSid = tfOUT.addSoundtrack(origAudio);
        assertEquals(origAudio.getSid(), audioSid);

        // Unknown audio sid throws IllegalArgumentException
        try {
            tfOUT.writeAudioData(new OggStreamAudioData(new byte[] { 1 }), audioSid + 999);
            fail("Expected IllegalArgumentException for unknown audio sid");
        } catch (IllegalArgumentException e) {
            // Expected
        }

        int origVideoCount = 0;
        int origAudioCount = 0;
        OggStreamAudioVisualData avd;
        while ((avd = tfOrig.getNextAudioVisualPacket()) != null) {
            if (avd instanceof TheoraVideoData) {
                origVideoCount++;
                tfOUT.writeVideoData((TheoraVideoData)avd);
            } else if (avd instanceof OggStreamAudioData) {
                origAudioCount++;
                tfOUT.writeAudioData((OggStreamAudioData)avd, audioSid);
            }
        }

        tfOrig.close();
        tfOUT.close();
        assertTrue(origVideoCount > 0);
        assertTrue(origAudioCount > 0);

        // Verify Ogg Skeleton EOS page precedes all media data packets
        OggFile rawOgg = new OggFile(new ByteArrayInputStream(baos.toByteArray()));
        OggPacketReader rawReader = rawOgg.getPacketReader();
        OggPacket firstPkt = rawReader.getNextPacket();
        assertTrue(SkeletonPacketFactory.isSkeletonStream(firstPkt));
        int skelSid = firstPkt.getSid();
        boolean sawSkeletonEos = false;
        OggPacket rawPkt;
        while ((rawPkt = rawReader.getNextPacket()) != null) {
            if (rawPkt.getSid() == skelSid) {
                if (rawPkt.isEndOfStream()) {
                    assertEquals(0, rawPkt.getData().length);
                    sawSkeletonEos = true;
                }
            } else if (rawPkt.getGranulePosition() > 0) {
                assertTrue("Skeleton EOS must precede all media data pages", sawSkeletonEos);
            }
        }
        assertTrue(sawSkeletonEos);
        rawOgg.close();

        // Re-read the multiplexed Theora + Vorbis + Skeleton file
        TheoraFile tfIN = new TheoraFile(new OggFile(
                new ByteArrayInputStream(baos.toByteArray())
        ));

        assertNotNull(tfIN.getSkeleton());
        assertTrue(tfIN.getSkeleton().hasWholeStream());
        assertEquals(2, tfIN.getSkeleton().getFisbones().size());
        assertNotNull(tfIN.getSkeleton().getBoneForStream(tfIN.getSid()));
        assertEquals(OggStreamIdentifier.THEORA_VIDEO.mimetype,
                tfIN.getSkeleton().getBoneForStream(tfIN.getSid()).getContentType());
        assertNotNull(tfIN.getSkeleton().getBoneForStream(audioSid));
        assertEquals(OggStreamIdentifier.OGG_VORBIS.mimetype,
                tfIN.getSkeleton().getBoneForStream(audioSid).getContentType());

        assertEquals(1, tfIN.getSoundtracks().size());
        OggAudioHeaders inAudio = tfIN.getSoundtrackStreams().get(audioSid);
        assertNotNull(inAudio);
        assertEquals(OggStreamIdentifier.OGG_VORBIS, inAudio.getType());
        assertEquals(origAudio.getTags().getVendor(), inAudio.getTags().getVendor());
        assertEquals(origAudio.getTags().getAllComments(), inAudio.getTags().getAllComments());
        assertEquals("Xiph.Org libtheora 1.1 20090822 (Thusnelda)", tfIN.getComments().getVendor());
        assertEquals("ffmpeg2theora-0.27", tfIN.getComments().getComments("ENCODER").get(0));
        assertEquals(2, tfIN.getComments().getAllComments().size());

        int readVideoCount = 0;
        int readAudioCount = 0;
        while ((avd = tfIN.getNextAudioVisualPacket()) != null) {
            if (avd instanceof TheoraVideoData) {
                readVideoCount++;
            } else if (avd instanceof OggStreamAudioData) {
                readAudioCount++;
            }
        }
        assertEquals(origVideoCount, readVideoCount);
        assertEquals(origAudioCount, readAudioCount);

        tfIN.close();
    }
}
