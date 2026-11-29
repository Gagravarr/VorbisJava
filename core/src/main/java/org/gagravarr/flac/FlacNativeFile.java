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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import org.gagravarr.flac.FlacTags.FlacTagsAsMetadata;
import org.gagravarr.ogg.IOUtils;

/**
 * This lets you work with FLAC files that
 *  are contained in a native FLAC Stream
 */
public class FlacNativeFile extends FlacFile {
   private InputStream input;
   private OutputStream output;
   private List<FlacAudioFrame> writtenAudio;
   
   /**
    * Opens the given file for reading
    */
   public FlacNativeFile(File f) throws IOException, FileNotFoundException {
      this(new FileInputStream(f));
   }
   
   /**
    * Opens the given FLAC file
    */
   public FlacNativeFile(InputStream inp) throws IOException {
      // Check the header
      byte[] header = new byte[4];
      IOUtils.readFully(inp, header);
      if(header[0] == (byte)'f' && header[1] == (byte)'L' &&
         header[2] == (byte)'a' && header[3] == (byte)'C') {
         // Good
      } else {
         throw new IllegalArgumentException("Not a FLAC file");
      }

      // First must be the FLAC info
      info = (FlacInfo)FlacMetadataBlock.create(inp); 

      // Read the rest of the Metadata blocks
      otherMetadata = new ArrayList<FlacMetadataBlock>();
      if(!info.isLastMetadataBlock()) {
         while(true) {
            FlacMetadataBlock m = FlacMetadataBlock.create(inp);
            if(m instanceof FlacTagsAsMetadata) {
               tags = ((FlacTagsAsMetadata)m).getTags();
            } else {
               otherMetadata.add(m);
            }

            if(m.isLastMetadataBlock()) {
               break;
            }
         }
      }

      // Rest is audio
      this.input = inp;
   }

   /**
    * Opens for writing.
    */
   public FlacNativeFile(OutputStream out) {
      this(out, new FlacInfo(), new FlacTags());
   }
   /**
    * Opens for writing, based on the settings
    *  from a pre-read file.
    */
   public FlacNativeFile(OutputStream out, FlacInfo info, FlacTags tags) {
      this.output = out;
      this.info = info;
      this.tags = tags;
      this.otherMetadata = new ArrayList<FlacMetadataBlock>();
      this.writtenAudio = new ArrayList<FlacAudioFrame>();
   }
   
	
   public FlacAudioFrame getNextAudioPacket() throws IOException {
       int skipped = 0;
       int b1 = 0;
       int b2 = input.read();
       while (b1 != -1 && b2 != -1) {
           b1 = b2;
           b2 = input.read();
           if (FlacAudioFrame.isFrameHeaderStart(b1, b2)) {
               if (skipped > 0)
                   System.err.println("Warning - had to skip " + skipped +
                           " bytes of junk data before finding the next packet header");
               return new FlacAudioFrame(b1, b2, input, info);
           }
           skipped++;
       }
       return null;
   }

   /**
    * Skips the audio data to the next packet with a granule
    *  of at least the given granule position.
    * Note that skipping backwards is not currently supported!
    */
   public void skipToGranule(long granulePosition) throws IOException {
       throw new RuntimeException("Not supported");
   }

   /**
    * Buffers the given audio ready for writing
    *  out. Data won't be written out yet, you
    *  need to call {@link #close()} to do that,
    *  because we assume you'll still be populating
    *  the Info/Comment objects
    */
   public void writeAudioData(FlacAudioFrame data) {
       writtenAudio.add(data);
   }

   /**
    * In Reading mode, will close the underlying ogg/flac
    *  file and free its resources.
    * In Writing mode, will write out the Info and 
    *  Comments objects, and then the audio data.
    */
   public void close() throws IOException {
       if(input != null) {
           input.close();
           input = null;
       } else if(output != null) {
           // Native FLAC stream marker
           output.write(IOUtils.toUTF8Bytes("fLaC"));

           // Collect metadata blocks: STREAMINFO first, then optional tags and other metadata
           List<byte[]> blocks = new ArrayList<byte[]>();
           blocks.add(info.getData());
           if(tags != null) {
               blocks.add(tags.write().getData());
           }
           if(otherMetadata != null) {
               for(FlacMetadataBlock m : otherMetadata) {
                   blocks.add(m.getData());
               }
           }

           // Write metadata blocks, setting the last-metadata-block flag only on the final block
           for(int i=0; i<blocks.size(); i++) {
               byte[] blockData = blocks.get(i);
               if(i == blocks.size() - 1) {
                   blockData[0] = (byte)(blockData[0] | FlacMetadataBlock.MASK_LASTBLOCK);
               } else {
                   blockData[0] = (byte)(blockData[0] & FlacMetadataBlock.MASK_BLOCKTYPE);
               }
               output.write(blockData);
           }

           // Write audio frames
           for(FlacAudioFrame fa : writtenAudio) {
               output.write(fa.getData());
           }

           output.close();
           output = null;
       }
   }
}
