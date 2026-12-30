package org.suixing.pocket;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Callable;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.UTF_8;

// Private no-backup directory, independent Keystore key. All I/O runs off the UI thread.
final class Store {
 static final int MAX=9*1024*1024;
 private final File dir;private final Callable<SecretKey> keys;
 private final int maxFiles,maxBytes;
 Store(File dir,Callable<SecretKey> keys){this(dir,keys,96,32*1024*1024);}
 Store(File dir,Callable<SecretKey> keys,int maxFiles,int maxBytes){
   this.dir=dir;this.keys=keys;this.maxFiles=maxFiles;this.maxBytes=maxBytes;
 }
 static Store pictures(File parent,Callable<SecretKey> keys){
   return new Store(new File(parent,"pictures-v1"),keys,256,96*1024*1024);
 }
 static String scope(String origin,String device,String cwd,String id){return origin+"\0"+device+"\0"+cwd+"\0"+id;}
 private File file(String scope)throws Exception{
   byte[] hash=MessageDigest.getInstance("SHA-256").digest(scope.getBytes(UTF_8));StringBuilder name=new StringBuilder();
   for(byte b:hash)name.append(Integer.toHexString(256+(b&255)).substring(1));return new File(dir,name+".bin");
 }
 String get(String scope){
   byte[] bytes=getBytes(scope);return bytes==null?null:new String(bytes,UTF_8);
 }
 byte[] getBytes(String scope){
   try{
     File f=file(scope);if(f.length()<28||f.length()>MAX+28)return null;
     byte[] b=Files.readAllBytes(f.toPath());Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
     c.init(Cipher.DECRYPT_MODE,keys.call(),new GCMParameterSpec(128,b,0,12));c.updateAAD(scope.getBytes(UTF_8));
     byte[] result=c.doFinal(b,12,b.length-12);f.setLastModified(System.currentTimeMillis());return result;
   }catch(Exception bad){return null;}
 }
 void put(String scope,String data)throws Exception{
   putBytes(scope,data.getBytes(UTF_8));
 }
 void putBytes(String scope,byte[] b)throws Exception{
   if(b.length>MAX||b.length+28>maxBytes)return;dir.mkdirs();File target=file(scope);
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,keys.call());c.updateAAD(scope.getBytes(UTF_8));
   byte[] iv=c.getIV();if(iv.length!=12)throw new IOException();byte[] encrypted=c.doFinal(b);
   File tmp=File.createTempFile("cache-",".tmp",dir);
   try{
     try(FileOutputStream out=new FileOutputStream(tmp)){out.write(iv);out.write(encrypted);}
     Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
   }finally{tmp.delete();}
   File[] files=dir.listFiles();if(files==null)return;
   Arrays.sort(files,(a,d)->Long.compare(d.lastModified(),a.lastModified()));long size=0;int n=0;
   for(File f:files)if(f.getName().endsWith(".tmp")||++n>maxFiles||(size+=f.length())>maxBytes)f.delete();
 }
 void clear(){File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();}
}
