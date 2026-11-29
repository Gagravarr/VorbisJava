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
package org.gagravarr.skeleton;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Date;

import junit.framework.TestCase;

import org.gagravarr.ogg.OggFile;
import org.gagravarr.ogg.OggPacket;
import org.gagravarr.ogg.OggPacketReader;
import org.gagravarr.ogg.OggPacketWriter;
import org.gagravarr.ogg.OggStreamIdentifier;

/**
 * Tests for writing and round-tripping Skeleton streams and packets
 */
public class TestSkeletonStreamWrite extends TestCase {
    private InputStream getTestFileV3() throws IOException {
        return this.getClass().getResourceAsStream("/testTheoraSkeletonCMML.ogg");
    }

    public void testFisheadV3RoundTrip() {
        SkeletonFishead head = new SkeletonFishead();
        head.setVersionMajor(3);
        head.setVersionMinor(0);
        head.setPresentationTimeNumerator(500L);
        head.setPresentationTimeDenominator(1000L);
        head.setBaseTimeNumerator(100L);
        head.setBaseTimeDenominator(1000L);
        head.setUtc((String)null);

        OggPacket pkt = head.write();
        assertEquals(64, pkt.getData().length);
        assertTrue(SkeletonPacketFactory.isSkeletonSpecial(pkt));

        SkeletonFishead parsed = new SkeletonFishead(pkt);
        assertEquals(3, parsed.getVersionMajor());
        assertEquals(0, parsed.getVersionMinor());
        assertEquals("3.0", parsed.getVersion());
        assertEquals(500L, parsed.getPresentationTimeNumerator());
        assertEquals(1000L, parsed.getPresentationTimeDenominator());
        assertEquals(100L, parsed.getBaseTimeNumerator());
        assertEquals(1000L, parsed.getBaseTimeDenominator());
        assertNull(parsed.getUtc());
        assertEquals(0L, parsed.getSegmentLength());
        assertEquals(0L, parsed.getContentOffset());
    }

    public void testFisheadV4RoundTrip() {
        SkeletonFishead head = new SkeletonFishead();
        assertEquals(4, head.getVersionMajor());
        assertEquals(0, head.getVersionMinor());

        head.setPresentationTimeNumerator(123456789012L);
        head.setPresentationTimeDenominator(1000000L);
        head.setBaseTimeNumerator(987654321098L);
        head.setBaseTimeDenominator(1000000L);
        head.setUtc("20261127T123456.789Z");
        head.setSegmentLength(0x010203040506L);
        head.setContentOffset(4096L);

        OggPacket pkt = head.write();
        assertEquals(80, pkt.getData().length);

        SkeletonFishead parsed = new SkeletonFishead(pkt);
        assertEquals(4, parsed.getVersionMajor());
        assertEquals(0, parsed.getVersionMinor());
        assertEquals("4.0", parsed.getVersion());
        assertEquals(123456789012L, parsed.getPresentationTimeNumerator());
        assertEquals(1000000L, parsed.getPresentationTimeDenominator());
        assertEquals(987654321098L, parsed.getBaseTimeNumerator());
        assertEquals(1000000L, parsed.getBaseTimeDenominator());
        assertEquals("20261127T123456.789Z", parsed.getUtc());
        assertEquals(0x010203040506L, parsed.getSegmentLength());
        assertEquals(4096L, parsed.getContentOffset());

        // Test setUtc(Date) formatting and round-trip (epoch = 1970-01-01T00:00:00.000Z)
        head.setUtc(new Date(0L));
        assertEquals("19700101T000000.000Z", head.getUtc());
        SkeletonFishead parsedDate = new SkeletonFishead(head.write());
        assertEquals("19700101T000000.000Z", parsedDate.getUtc());

        // Invalid UTC string length throws IllegalArgumentException
        try {
            head.setUtc("2026-11-27");
            fail("Expected IllegalArgumentException for non-20-char UTC string");
        } catch (IllegalArgumentException e) {
            // Expected
        }
        try {
            // 20 Java chars, but 21 UTF-8 bytes
            head.setUtc("20261127T123456.78\u00e9Z");
            fail("Expected IllegalArgumentException for non-20-byte UTF-8 UTC string");
        } catch (IllegalArgumentException e) {
            // Expected
        }
    }

    public void testFisboneRoundTrip() {
        // Default constructor should produce a valid serializable fisbone
        SkeletonFisbone defaultBone = new SkeletonFisbone();
        SkeletonFisbone parsedDefault = new SkeletonFisbone(defaultBone.write());
        assertEquals(OggStreamIdentifier.UNKNOWN.mimetype, parsedDefault.getContentType());

        // Full field round-trip
        SkeletonFisbone bone = new SkeletonFisbone();
        bone.setSerialNumber(0x12345678);
        bone.setNumHeaderPackets(3);
        bone.setGranulerateNumerator(30000L);
        bone.setGranulerateDenominator(1001L);
        bone.setBaseGranule(1234567890123L);
        bone.setPreroll(2);
        bone.setGranuleShift((byte)6);
        bone.setContentType(OggStreamIdentifier.THEORA_VIDEO.mimetype);
        bone.getMessageHeaders().put("Role", "video/main");
        bone.getMessageHeaders().put("Name", "video_1");

        OggPacket pkt = bone.write();
        assertTrue(SkeletonPacketFactory.isSkeletonSpecial(pkt));

        SkeletonFisbone parsed = new SkeletonFisbone(pkt);
        assertEquals(0x12345678, parsed.getSerialNumber());
        assertEquals(3, parsed.getNumHeaderPackets());
        assertEquals(30000L, parsed.getGranulerateNumerator());
        assertEquals(1001L, parsed.getGranulerateDenominator());
        assertEquals(1234567890123L, parsed.getBaseGranule());
        assertEquals(2, parsed.getPreroll());
        assertEquals((byte)6, parsed.getGranuleShift());
        assertEquals(OggStreamIdentifier.THEORA_VIDEO.mimetype, parsed.getContentType());
        assertEquals("video/main", parsed.getMessageHeaders().get("Role"));
        assertEquals("video_1", parsed.getMessageHeaders().get("Name"));
        assertEquals(3, parsed.getMessageHeaders().size());
    }

    public void testSkeletonStreamRoundTrip() throws IOException {
        int videoSid = 1001;
        int audioSid = 2002;
        SkeletonStream skelOut = new SkeletonStream(new int[] { videoSid, audioSid });

        skelOut.getFishead().setUtc("20261127T010203.004Z");
        skelOut.getFishead().setSegmentLength(1024L);
        skelOut.getFishead().setContentOffset(256L);

        SkeletonFisbone videoBone = skelOut.getBoneForStream(videoSid);
        assertNotNull(videoBone);
        videoBone.setContentType(OggStreamIdentifier.THEORA_VIDEO.mimetype);
        videoBone.setNumHeaderPackets(3);
        videoBone.setGranulerateNumerator(25);
        videoBone.setGranulerateDenominator(1);

        SkeletonFisbone audioBone = skelOut.getBoneForStream(audioSid);
        assertNotNull(audioBone);
        audioBone.setContentType(OggStreamIdentifier.OGG_VORBIS.mimetype);
        audioBone.setNumHeaderPackets(3);
        audioBone.setGranulerateNumerator(44100);
        audioBone.setGranulerateDenominator(1);

        // Duplicate and invalid SIDs are rejected
        try {
            skelOut.addBoneForStream(videoSid);
            fail("Expected IllegalArgumentException for duplicate sid");
        } catch (IllegalArgumentException e) {
            // Expected
        }
        try {
            skelOut.addBoneForStream(-1);
            fail("Expected IllegalArgumentException for invalid sid -1");
        } catch (IllegalArgumentException e) {
            // Expected
        }
        assertEquals(2, skelOut.getFisbones().size());

        // Write the skeleton stream to an OggFile
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        OggFile oggOut = new OggFile(baos);
        int skelSid = 777;
        OggPacketWriter writer = oggOut.getPacketWriter(skelSid);
        writer.bufferPacket(skelOut.getFishead().write(), true);
        for (SkeletonFisbone bone : skelOut.getFisbones()) {
            writer.bufferPacket(bone.write(), true);
        }
        writer.close();
        oggOut.close();

        // Read back into SkeletonStream
        OggFile oggIn = new OggFile(new ByteArrayInputStream(baos.toByteArray()));
        OggPacketReader r = oggIn.getPacketReader();
        OggPacket first = r.getNextPacket();
        assertNotNull(first);
        assertTrue(SkeletonPacketFactory.isSkeletonStream(first));

        SkeletonStream skelIn = new SkeletonStream(first);
        assertEquals(skelSid, skelIn.getSid());
        assertFalse(skelIn.hasWholeStream());

        OggPacket p;
        while ((p = r.getNextPacketWithSid(skelSid)) != null) {
            skelIn.processPacket(p);
        }
        oggIn.close();

        assertTrue(skelIn.hasWholeStream());
        assertEquals("4.0", skelIn.getFishead().getVersion());
        assertEquals("20261127T010203.004Z", skelIn.getFishead().getUtc());
        assertEquals(1024L, skelIn.getFishead().getSegmentLength());
        assertEquals(256L, skelIn.getFishead().getContentOffset());

        assertEquals(2, skelIn.getFisbones().size());
        assertEquals(OggStreamIdentifier.THEORA_VIDEO.mimetype,
                skelIn.getBoneForStream(videoSid).getContentType());
        assertEquals(25L, skelIn.getBoneForStream(videoSid).getGranulerateNumerator());
        assertEquals(OggStreamIdentifier.OGG_VORBIS.mimetype,
                skelIn.getBoneForStream(audioSid).getContentType());
        assertEquals(44100L, skelIn.getBoneForStream(audioSid).getGranulerateNumerator());
        assertEquals(1, skelIn.getKeyFrames().size());
        assertEquals(0, skelIn.getKeyFrames().get(0).getData().length);
    }

    public void testReadWriteReadV3() throws IOException {
        OggFile origOgg = new OggFile(getTestFileV3());
        OggPacketReader origReader = origOgg.getPacketReader();
        OggPacket first = origReader.getNextPacket();
        assertTrue(SkeletonPacketFactory.isSkeletonStream(first));

        SkeletonStream orig = new SkeletonStream(first);
        OggPacket p;
        while ((p = origReader.getNextPacketWithSid(orig.getSid())) != null) {
            orig.processPacket(p);
        }
        origOgg.close();

        assertTrue(orig.hasWholeStream());
        assertEquals(2, orig.getFisbones().size());

        // Re-serialize through OggFile
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        OggFile outOgg = new OggFile(baos);
        OggPacketWriter w = outOgg.getPacketWriter(orig.getSid());
        w.bufferPacket(orig.getFishead().write(), true);
        for (SkeletonFisbone bone : orig.getFisbones()) {
            w.bufferPacket(bone.write(), true);
        }
        w.close();
        outOgg.close();

        // Read back and verify all fields survived
        OggFile inOgg = new OggFile(new ByteArrayInputStream(baos.toByteArray()));
        OggPacketReader inReader = inOgg.getPacketReader();
        SkeletonStream copy = new SkeletonStream(inReader.getNextPacket());
        while ((p = inReader.getNextPacketWithSid(copy.getSid())) != null) {
            copy.processPacket(p);
        }
        inOgg.close();

        assertTrue(copy.hasWholeStream());
        assertEquals(orig.getSid(), copy.getSid());
        assertEquals(orig.getFishead().getVersion(), copy.getFishead().getVersion());
        assertEquals(orig.getFishead().getPresentationTimeDenominator(),
                copy.getFishead().getPresentationTimeDenominator());
        assertEquals(orig.getFishead().getBaseTimeDenominator(),
                copy.getFishead().getBaseTimeDenominator());
        assertEquals(orig.getFisbones().size(), copy.getFisbones().size());

        for (SkeletonFisbone origBone : orig.getFisbones()) {
            SkeletonFisbone copyBone = copy.getBoneForStream(origBone.getSerialNumber());
            assertNotNull(copyBone);
            assertEquals(origBone.getNumHeaderPackets(), copyBone.getNumHeaderPackets());
            assertEquals(origBone.getGranulerateNumerator(), copyBone.getGranulerateNumerator());
            assertEquals(origBone.getGranulerateDenominator(), copyBone.getGranulerateDenominator());
            assertEquals(origBone.getBaseGranule(), copyBone.getBaseGranule());
            assertEquals(origBone.getPreroll(), copyBone.getPreroll());
            assertEquals(origBone.getGranuleShift(), copyBone.getGranuleShift());
            assertEquals(origBone.getContentType(), copyBone.getContentType());
        }
    }
}
