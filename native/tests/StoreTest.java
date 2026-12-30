package org.suixing.pocket;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import javax.crypto.*;
import static org.suixing.pocket.Model.*;
class StoreTest {
 static void check(ArrayList<Row> rows)throws Exception{
   File root=Files.createTempDirectory(Paths.get("../temp"),"pocket-cache-").toFile();
   try{
     SecretKey key=KeyGenerator.getInstance("AES").generateKey();Store store=new Store(root,()->key);
     String id=Store.scope("origin","device","folder","chat");String content=snapshot(rows,"revision").toString();store.put(id,content);
     Store reopened=new Store(root,()->key);assert content.equals(reopened.get(id));
     assert reopened.get(Store.scope("another","device","folder","chat"))==null;
     assert reopened.get(Store.scope("origin","device2","folder","chat"))==null;
     assert reopened.get(Store.scope("origin","device","folder2","chat"))==null;
     assert reopened.get(Store.scope("origin","device","folder","chat2"))==null;
     String revision="b".repeat(64);String window=snapshot(rows,revision,38).toString();
     store.put(id,window);org.json.JSONObject cached=new org.json.JSONObject(reopened.get(id));
     assert cursor(cached)==38 && history(cached).size()==4 && str(cached,"revision").equals(revision);
     assert cursor(new org.json.JSONObject(content))==0;
     var data=obj("revision",revision,"before",30,"total",42);
     assert validWindow(data,38,42,8) && !validWindow(data,38,42,9) && !validWindow(data,38,41,8);
     var delta=obj("revision",revision,"appendAt",42,"total",44);
     assert validDelta(delta,42,2)&&!validDelta(delta,40,2)&&!validDelta(delta,42,3);
     File file=root.listFiles()[0];byte[] b=Files.readAllBytes(file.toPath());assert !new String(b,"UTF-8").contains("revision");b[b.length-1]^=1;Files.write(file.toPath(),b);assert reopened.get(id)==null;
     for(int i=0;i<110;i++)store.put(id+i,"data");assert root.list().length<=96;
     store.clear();assert root.list().length==0;
     checkPhotos(root,key,id);
     System.out.println("PASS: encrypted cold restart, device/thread scope, tamper rejection, eviction and purge");
   }finally{for(File f:root.listFiles())f.delete();root.delete();}
 }
 static void checkPhotos(File root,SecretKey key,String id)throws Exception{
   File images=new File(root,"pictures-v1");Store photos=Store.pictures(root,()->key);
   String ref=id+"\0img:"+"a".repeat(64);byte[] raw=new byte[1024*1024];new Random(17).nextBytes(raw);
   try{
     photos.putBytes(ref,raw);
     Store cold=Store.pictures(root,()->key);assert Arrays.equals(raw,cold.getBytes(ref));
     assert cold.getBytes(ref+"another")==null && new Store(root,()->key).getBytes(ref)==null;
     File f=images.listFiles()[0];byte[] bytes=Files.readAllBytes(f.toPath());
     assert bytes.length==raw.length+28&&!Arrays.equals(raw,Arrays.copyOfRange(bytes,12,12+raw.length));
     bytes[23]^=1;Files.write(f.toPath(),bytes);assert cold.getBytes(ref)==null;
     cold.putBytes(ref,raw);assert Arrays.equals(raw,cold.getBytes(ref));cold.clear();
     Store tiny=new Store(images,()->key,3,120);tiny.putBytes("old",new byte[26]);
     assert images.listFiles()[0].setLastModified(10000);tiny.putBytes("new",new byte[40]);
     assert tiny.getBytes("old")==null && tiny.getBytes("new").length==40;
     tiny.clear();assert images.list().length==0;
   }finally{photos.clear();images.delete();}
   PhotoQueue<Object> q=new PhotoQueue<>();Object a=new Object(),b=new Object(),c=new Object();
   q.add(ref,a);assert q.get(ref)==a;q.enqueue(a);q.enqueue(b);q.enqueue(c);
   assert q.next()==a&&q.next()==b&&q.next()==null;
   q.release(b);assert q.next()==c;q.enqueue(b);q.reset(false);q.add(ref,b);q.enqueue(b);
   assert q.next()==null;q.finish(ref,a);assert q.get(ref)==b&&q.next()==b;
   q.reset(true);assert q.next()==null&&q.get(ref)==null;
   System.out.println("PASS: encrypted binary photos, isolation, repair, quota, purge and bounded queue across reselect");
 }
}
