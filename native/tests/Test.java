package org.suixing.pocket;
import java.util.*;
import org.json.*;
import static org.suixing.pocket.Model.*;
class Test {
 public static void main(String[] args)throws Exception{
   ControlsTest.run();DeliveryTest.run();
   LinkedHashMap<String,Chat> all=new LinkedHashMap<>();
   merge(all,"A",new JSONArray().put(obj("id","1","title","示例项目","lastUsedAt",3)).put(obj("id","1","title","旧标题","lastUsedAt",1)));
   merge(all,"B",new JSONArray().put(obj("id","1","title","重复项")).put(obj("id","2","title","示例项目")));
   assert all.size()==2 && all.get("1").name.equals("示例项目") && all.get("1").cwd.equals("A");
   JSONArray items=new JSONArray();
   for(int i=0;i<120;i++){items.put(obj("type","userMessage","content",new JSONArray().put(obj("type","text","text","问题"+i))));for(int j=0;j<8;j++) items.put(obj("type","commandExecution","command","test"));items.put(obj("type","agentMessage","text","回答"+i));}
   items.put(obj("type","userMessage","content",new JSONArray().put(obj("type","image","url","data:image/png;base64,AA==")).put(obj("type","localImage","path","C:/never-read.png")).put(obj("type","image","url","https://not-loaded.example/"))));
   List<Row> rows=history(obj("thread",obj("turns",new JSONArray().put(obj("items",items))),"messages",new JSONArray()));
   assert rows.size()==363 && rows.get(0).text.equals("问题0") && rows.get(1).count==8;
   assert rows.get(360).kind==IMAGE && rows.get(361).kind==INFO && rows.get(362).kind==INFO;
   assert start(rows,20)>0 && start(rows,300)==0;
   assert history(obj("messages",new JSONArray().put(obj("role","assistant","content","old")))).get(0).text.equals("old");
   String origin="https://pc.demo.ts.net", token="a".repeat(43), suffix="/?token="+token;
   Pairing pair=enrollment(origin+suffix);
   assert pair!=null && pair.origin.equals(origin) && pair.token.equals(token);
   assert enrollment(null)==null && enrollment(origin+suffix+"&extra=1")==null;
   for(String bad:List.of("http://pc.demo.ts.net","https://pc.demo.ts.net.evil.org","https://pc.demo.ts.net@evil.org",
        "https://pc.demo.ts.net:443","https://pc.demo.ts.net/path","https://-pc.demo.ts.net","https://example.org"))
     assert enrollment(bad+suffix)==null : bad;
   ArrayList<Row> compact=history(obj("rows",new JSONArray("[[1,\"问题\"],[4,\""+"a".repeat(64)+"\"],[3,\"工具\",6],[2,\"回答\"]]")));
   assert compact.size()==4 && compact.get(1).kind==IMAGE && compact.get(2).count==6;
   assert history(obj("rows",new JSONArray("[[4,\"file:///test.png\"]]"))).get(0).kind==INFO;
   StoreTest.check(compact); ReadingTest.check();
   System.out.println("PASS: IDs, 120 turns, tool folding, history pages, image boundaries, QR validation");
 }
}
