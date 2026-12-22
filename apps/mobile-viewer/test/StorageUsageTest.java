package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class StorageUsageTest {
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("ws-storage");
        try{
            File files=Files.createDirectories(root.resolve("files")).toFile(),offline=Files.createDirectories(root.resolve("files/offline")).toFile(),trash=Files.createDirectories(root.resolve("files/trash")).toFile(),cache=Files.createDirectories(root.resolve("cache")).toFile(),updates=Files.createDirectories(root.resolve("cache/updates")).toFile();
            Path original=Files.write(offline.toPath().resolve("original"),new byte[120]);
            Files.createLink(trash.toPath().resolve("shared"),original);
            Files.write(trash.toPath().resolve("unique"),new byte[80]);
            Files.write(updates.toPath().resolve("verified.apk"),new byte[32]);
            Files.write(cache.toPath().resolve("preview"),new byte[10]);
            Files.write(files.toPath().resolve("journal"),new byte[25]);
            Files.createSymbolicLink(cache.toPath().resolve("outside"),original);
            StorageUsage u=new StorageUsage((f,a)->String.valueOf(a.fileKey()));
            u.count("offline",offline,Collections.emptySet());u.count("trash",trash,Collections.emptySet());
            u.count("cache",cache,StorageUsage.skip(updates));u.count("updates",updates,Collections.emptySet());
            u.count("other",files,StorageUsage.skip(offline,trash));
            if(u.total()!=267||u.sizes.get("offline")!=120||u.sizes.get("trash")!=80||u.sizes.get("cache")!=10||u.sizes.get("updates")!=32||u.sizes.get("other")!=25||u.incomplete)throw new AssertionError(u.sizes);
            if(!Files.exists(original)||!Files.exists(updates.toPath().resolve("verified.apk")))throw new AssertionError("Accounting must not delete files");
            System.out.println("Storage overview: linked-file deduplication, separate caches and updates, safe read-only scan: PASS");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}
