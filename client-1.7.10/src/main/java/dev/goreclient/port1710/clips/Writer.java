package dev.goreclient.port1710.clips;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Something that turns finished pictures and sound into a file. */
interface Writer {
    /** Where the next picture goes, NV12 or P010. */
    ByteBuffer picture() throws IOException;
    void pictureDone() throws IOException;
    /** Both ears, 16 bits, little end first. */
    void sound(byte[] pcm, int count) throws IOException;
    /** Finishes the file. */
    void close() throws IOException;
    /** Gives up. */
    void end();
    boolean hardware();
}
