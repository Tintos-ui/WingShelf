package de.eaglemobile.viewer;
import java.io.*;
import java.nio.file.*;
final class Tracks {
 public static void main(String[] args)throws Exception{
  for(int i=0;i<2;i++){
   File file=Files.createTempFile("probe",".m4s").toFile();
   try{
    try(OutputStream out=new FileOutputStream(file)){
     for(String name:new String[]{"init-"+i,"p-"+i+"-1","p-"+i+"-2"})
      Files.copy(Path.of("src/androidTest/assets/"+name+".m4s"),out);
    }
    System.out.println("ClearFragments "+i+" samples "+ClearFragments.inspect(file,i==0,8000,()->false));
   }finally{file.delete();}
  }
 }
}
