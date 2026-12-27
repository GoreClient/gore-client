package dev.goreclient.port1710.guard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Properties;
import java.util.function.Supplier;

/** One client-thread writer per file. Never save defaults over a failed read. */
public final class ProtectedProperties {
    @FunctionalInterface
    public interface Validator { void check(Properties values) throws IOException; }

    private final Supplier<Path> locate;
    private final int maximum;
    private final String name;
    private Path opened;
    private byte[] observed;
    private boolean loaded;
    private boolean blocked;

    public ProtectedProperties(Supplier<Path> locate, int maximum, String name) {
        this.locate=locate;
        this.maximum=maximum;
        this.name=name;
    }

    public boolean readOnly() { return blocked; }
    public String notice() {
        return name+" protected. Back up or repair the file, then restart.";
    }

    public Properties load(Validator validator) throws IOException {
        if(blocked)throw new IOException(notice());
        try {
            Path path=locate.get();
            byte[] original=patientRead(path);
            Properties result=new Properties();
            if(original!=null){
                result.load(new ByteArrayInputStream(original));
                validator.check(result);
            }
            opened=path;
            observed=digest(original);
            loaded=true;
            return result;
        } catch(IOException | IllegalArgumentException | IllegalStateException | SecurityException ex) {
            blocked=true;
            throw new IOException(notice(),ex);
        }
    }

    public void save(Properties values, String comment) throws IOException {
        if(blocked||!loaded)throw new IOException(notice());
        verify();
        Files.createDirectories(opened.getParent());
        Path temporary=Files.createTempFile(opened.getParent(),".gore1710-props-", ".tmp");
        try {
            try(OutputStream output=Files.newOutputStream(temporary)){values.store(output,comment);}
            byte[] serialized=boundedRead(temporary);
            if(serialized==null)throw new IOException("Temporary settings not found");
            verify();
            if(observed==null){
                // No replace option: do not overwrite a file that appeared since load.
                try {Files.move(temporary,opened);}
                catch(FileAlreadyExistsException ex){blocked=true;throw new IOException(notice(),ex);}
            }else{
                try {Files.move(temporary,opened,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException ex){Files.move(temporary,opened,StandardCopyOption.REPLACE_EXISTING);}
            }
            observed=digest(serialized);
        } finally {Files.deleteIfExists(temporary);}
    }

    private void verify() throws IOException {
        boolean same;
        try{same=opened.equals(locate.get())&&Arrays.equals(observed,digest(patientRead(opened)));}
        catch(IOException | IllegalStateException | SecurityException ex){
            // Not readable right now (a backup or virus scan). Nothing is known to have changed, so a retry may work.
            throw new IOException(name+" could not be read just now. Try again.",ex);
        }
        if(!same){
            blocked=true;
            throw new IOException(notice(),new IOException("Settings changed outside this game session"));
        }
    }

    /** Another program may hold the file for a moment. */
    private byte[] patientRead(Path path) throws IOException {
        for(int attempt=0;;attempt++){
            try{return boundedRead(path);}
            catch(FileSystemException busy){if(attempt==3)throw busy;}
            try{Thread.sleep(40);}
            catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new IOException("Interrupted",stopped);}
        }
    }

    private byte[] boundedRead(Path path) throws IOException {
        BasicFileAttributes info;
        try {info=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);}
        catch(NoSuchFileException missing){return null;}
        if(!info.isRegularFile()||info.size()>maximum)
            throw new IOException("Settings are not a regular file or exceed the size limit");
        byte[] buffer=new byte[Math.min(maximum+1,8192)];
        try(InputStream input=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream((int)info.size());
            for(int n;(n=input.read(buffer,0,Math.min(buffer.length,maximum+1-bytes.size())))!=-1;){
                if(bytes.size()+n>maximum)throw new IOException("Settings exceed the size limit");
                bytes.write(buffer,0,n);
            }
            return bytes.toByteArray();
        }
    }

    private static byte[] digest(byte[] input) {
        if(input==null)return null;
        try {return MessageDigest.getInstance("SHA-256").digest(input);}
        catch(NoSuchAlgorithmException ex){throw new AssertionError(ex);}
    }
}

