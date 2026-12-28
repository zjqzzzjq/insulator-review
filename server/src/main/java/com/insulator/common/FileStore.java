package com.insulator.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class FileStore {
    private final Path root;
    public FileStore(@Value("${app.file-root}") String root) throws IOException {
        this.root = Path.of(root).toAbsolutePath().normalize(); Files.createDirectories(this.root);
    }
    public Path root() { return root; }
    public String store(byte[] bytes, long taskId, String sha256, String extension) throws IOException {
        String ext = extension.toLowerCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("jpg", "jpeg", "png").contains(ext)) throw new IOException("unsupported extension");
        Path directory = root.resolve("origin").resolve(Long.toString(taskId)).normalize();
        ensureInsideRoot(directory); Files.createDirectories(directory);
        Path target = directory.resolve(sha256 + "." + ext).normalize(); ensureInsideRoot(target);
        if (Files.exists(target)) throw new IOException("target already exists");
        Path temp = Files.createTempFile(directory, ".upload-", ".tmp");
        try { Files.write(temp, bytes); Files.move(temp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
        catch (IOException ex) { Files.deleteIfExists(temp); throw ex; }
        return root.relativize(target).toString().replace('\\', '/');
    }
    public String storeThumbnail(byte[] bytes, long taskId, String sha256) throws IOException {
        Path directory=root.resolve("thumb").resolve(Long.toString(taskId)).normalize();ensureInsideRoot(directory);Files.createDirectories(directory);
        Path target=directory.resolve(sha256+".jpg").normalize();ensureInsideRoot(target);
        Path temp=Files.createTempFile(directory,".thumbnail-",".tmp");
        try {
            var source=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
            if(source==null)throw new IOException("unsupported image data");
            double scale=Math.min(512.0/Math.max(source.getWidth(),source.getHeight()),1.0);
            int w=Math.max(1,(int)Math.round(source.getWidth()*scale)),h=Math.max(1,(int)Math.round(source.getHeight()*scale));
            var image=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_RGB);
            var graphics=image.createGraphics();graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);graphics.drawImage(source,0,0,w,h,null);graphics.dispose();
            if(!javax.imageio.ImageIO.write(image,"jpg",temp.toFile()))throw new IOException("JPEG writer unavailable");
            try{Files.move(temp,target,java.nio.file.StandardCopyOption.ATOMIC_MOVE);}catch(java.nio.file.FileAlreadyExistsException alreadyExists){Files.deleteIfExists(temp);}
        }catch(IOException ex){Files.deleteIfExists(temp);throw ex;}
        return root.relativize(target).toString().replace('\\','/');
    }
    public Path resolve(String key) throws IOException {
        if(key==null||key.isBlank())throw new IOException("file key is empty");
        Path candidate=root.resolve(key).normalize();ensureInsideRoot(candidate);
        Path existing=candidate;
        while(!Files.exists(existing)&&existing!=null&&!existing.equals(root))existing=existing.getParent();
        if(existing!=null&&Files.exists(existing)&&!existing.toRealPath().startsWith(root.toRealPath()))throw new IOException("file path escapes configured data root");
        if(!Files.isRegularFile(candidate))throw new IOException("file not found");
        return candidate;
    }
    public String absoluteRoot() { return root.toString(); }
    public void deleteTaskFiles(long taskId) throws IOException {
        for (String kind : java.util.List.of("origin", "thumb")) {
            Path directory = root.resolve(kind).resolve(Long.toString(taskId)).normalize();
            ensureInsideRoot(directory);
            if (!Files.exists(directory)) continue;
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    ensureInsideRoot(path);
                    Files.deleteIfExists(path);
                }
            }
        }
    }
    private void ensureInsideRoot(Path path) throws IOException {if(!path.toAbsolutePath().normalize().startsWith(root))throw new IOException("file path escapes configured data root");}
}
