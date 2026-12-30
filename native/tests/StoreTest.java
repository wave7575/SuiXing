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
     System.out.println("PASS: encrypted cold restart, device/thread scope, tamper rejection, eviction and purge");
   }finally{for(File f:root.listFiles())f.delete();root.delete();}
 }
}
