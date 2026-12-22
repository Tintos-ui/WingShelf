package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

/** Read-only, bounded-scope file accounting. Linked originals count once. */
final class StorageUsage {
    interface Identity { String key(File file,BasicFileAttributes attrs)throws IOException; }
    final Map<String,Long> sizes=new LinkedHashMap<>();
    private final Set<String> seen=new HashSet<>();
    private final Identity identity;
    boolean incomplete=false;
    StorageUsage(Identity identity){this.identity=identity;}
    void count(String category,File root,Set<String> skip){
        sizes.putIfAbsent(category,0L);
        if(!root.exists())return;
        try{
            Files.walkFileTree(root.toPath(),new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes a){
                    if(!dir.equals(root.toPath())&&skip.contains(dir.toAbsolutePath().normalize().toString()))return FileVisitResult.SKIP_SUBTREE;
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path path,BasicFileAttributes a)throws IOException{
                    if(!a.isRegularFile()||skip.contains(path.toAbsolutePath().normalize().toString()))return FileVisitResult.CONTINUE;
                    String key=identity.key(path.toFile(),a);
                    if(key==null){incomplete=true;key=path.toAbsolutePath().normalize().toString();}
                    if(seen.add(key))sizes.put(category,Math.addExact(sizes.get(category),a.size()));
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path file,IOException e){incomplete=true;return FileVisitResult.CONTINUE;}
            });
        }catch(Exception e){incomplete=true;}
    }
    long total(){long n=0;for(long bytes:sizes.values())n+=bytes;return n;}
    static Set<String> skip(File... paths){Set<String> s=new HashSet<>();for(File f:paths)s.add(f.toPath().toAbsolutePath().normalize().toString());return s;}
}
