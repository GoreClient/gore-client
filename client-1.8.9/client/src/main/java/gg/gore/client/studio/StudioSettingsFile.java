package gg.gore.client.studio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Objects;
import java.util.Properties;

/** The bounded Java Properties format used by older Gore versions. No game state here. */
final class StudioSettingsFile {
    static final int MAX_BYTES = 1024 * 1024;

    static final class Version {
        private final byte[] bytes;
        final Properties properties;

        private Version(byte[] bytes,Properties properties){
            this.bytes=bytes;this.properties=properties;
        }
        boolean exists(){return bytes!=null;}
        boolean sameBytes(Version other){return other!=null&&Arrays.equals(bytes,other.bytes);}
    }

    static final class Changed extends IOException {
        private static final long serialVersionUID=1L;
    }

    static Version read(Path file)throws IOException{
        byte[] bytes=readBytes(file);
        Properties parsed=new Properties();
        if(bytes!=null){
            // Properties.load tolerates raw binary control bytes as unknown keys;
            // our writer only emits escaped controls and standard whitespace.
            for(byte b:bytes)if((b>=0&&b<32&&b!=9&&b!=10&&b!=12&&b!=13)||b==127)throw new IOException("Invalid settings data");
            // Keep InputStream's ISO-8859-1 and escaped Unicode semantics.
            parsed.load(new ByteArrayInputStream(bytes));
        }
        return new Version(bytes,parsed);
    }

    private static byte[] readBytes(Path file)throws IOException{
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return null;
        BasicFileAttributes before=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!before.isRegularFile()||before.size()>MAX_BYTES)throw new IOException("Settings file is not a bounded regular file");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream((int)before.size());
        try(InputStream in=Files.newInputStream(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
            byte[] buffer=new byte[8192];
            for(int n;(n=in.read(buffer))!=-1;){
                if(n>MAX_BYTES-bytes.size())throw new IOException("Settings file grew past the read limit");
                bytes.write(buffer,0,n);
            }
        }
        BasicFileAttributes after=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!after.isRegularFile()||before.size()!=bytes.size()||after.size()!=bytes.size()
                ||!before.lastModifiedTime().equals(after.lastModifiedTime())||!Objects.equals(before.fileKey(),after.fileKey()))
            throw new Changed();
        return bytes.toByteArray();
    }

    static Version replace(Path file,Version expected,Properties next)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        next.store(bytes,"Gore Client");
        if(bytes.size()>MAX_BYTES)throw new IOException("Settings exceed the size limit");
        byte[] payload=bytes.toByteArray();
        Path dir=file.getParent();
        Files.createDirectories(dir);
        Path tmp=Files.createTempFile(dir,".gore-studio-",".tmp");
        try{
            try(FileChannel channel=FileChannel.open(tmp,StandardOpenOption.WRITE)){
                ByteBuffer buffer=ByteBuffer.wrap(payload);
                while(buffer.hasRemaining())channel.write(buffer);
                channel.force(true);
            }
            // Refuse a stale writer even on a same-length edit. No replace on
            // first creation; no non-atomic fallback for replacing an old file.
            if(!Arrays.equals(expected.bytes,readBytes(file)))throw new Changed();
            if(expected.exists())Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            else Files.move(tmp,file);
            return new Version(payload,next);
        }finally{
            try{Files.deleteIfExists(tmp);}
            catch(IOException|SecurityException ignored){/* A cleanup failure cannot undo a committed replacement. */}
        }
    }

    private StudioSettingsFile(){}
}
