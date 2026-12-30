package org.suixing.pocket;
import java.util.*;
import org.json.*;
import static org.suixing.pocket.Model.*;
import static org.suixing.pocket.Delivery.State.*;
final class DeliveryTest {
 static void run()throws Exception{
   ArrayList<Row> rows=new ArrayList<>();add(rows,BOT,"previous");
   String img="data:image/jpeg;base64,AA==";
   Delivery d=new Delivery("one","i1","draft");
   JSONObject accepted=obj("clientRequestId","one","state","submitted","threadId","a","instanceId","i1");
   assert !d.observeError("other failure");d.echo(1);
   assert d.boundary(1)&&!d.commit(rows,img)&&rows.size()==1;
   assert d.receipt(accepted,"other")==WAIT;
   assert d.receipt(obj("clientRequestId","unrelated","state","submitted"),"a")==WAIT;
   assert d.receipt(obj("clientRequestId","one","instanceId","i2","state","submitted"),"a")==WAIT;
   assert d.observeError("turn/start 失败：thread example already has an active writer");
   assert d.ack(obj("ok",false,"errorCode","turn_start_failed","error","runtime rejected"),"a")==REJECTED;
   assert d.failure().equals(Delivery.CONFLICT)&&!d.failure().contains("example");
   assert !d.commit(rows,img)&&rows.size()==1&&d.text.equals("draft");
   assert d.receipt(accepted,"a")==REJECTED;
   d=new Delivery("one","i1","question");d.echo(1);add(rows,BOT,"early reply");d.echo(2);
   assert d.receipt(accepted,"a")==ACCEPTED&&d.commit(rows,img);
   assert d.ack(obj("ok",true,"receipt",accepted),"a")==ACCEPTED&&!d.commit(rows,img);
   assert rows.size()==4&&rows.get(1).kind==IMAGE&&rows.get(2).text.equals("question")&&rows.get(3).text.equals("early reply");
   d=new Delivery("one","i1","");assert d.ack(obj("ok",true,"receipt",accepted),"")==ACCEPTED;
   assert d.commit(rows,img)&&rows.size()==5&&rows.get(4).kind==IMAGE;
   d=new Delivery("one","i1","queued");assert d.ack(obj("ok",true,"receipt",obj("clientRequestId","one","state","queued")),"a")==QUEUED;
   assert !d.commit(rows,img);d.echo(5);assert d.receipt(accepted,"a")==ACCEPTED&&d.commit(rows,null);
   d=new Delivery("one","i1","pending");d.echo(6);assert d.ack(obj("ok",false,"error","请求超时"),"a")==UNKNOWN;
   assert d.failure().equals(Delivery.UNCERTAIN)&&!d.commit(rows,null)&&d.receipt(accepted,"a")==UNKNOWN;
   d=new Delivery("one","i1","pending");assert d.ack(obj("ok",true,"threadId","wrong","receipt",accepted),"a")==UNKNOWN;
   d=new Delivery("one","i1","pending");assert d.ack(obj("ok",true,"receipt",obj("clientRequestId","two","state","submitted")),"a")==UNKNOWN;
   JSONObject fork=obj("ok",true,"threadId","b","sessionId","b","instanceId","i2","cwd","mock");
   assert Delivery.validFork(fork,"mock","a","i1")&&!Delivery.validFork(fork,"wrong","a","i1");
   assert !Delivery.validFork(fork,"mock","b","i1")&&!Delivery.validFork(fork,"mock","a","i2");
   assert !Delivery.validFork(fork.put("sessionId","c"),"mock","a","i1");
   System.out.println("PASS: writer rejection, no phantom draft, early reply ordering, receipts, queued, timeout, duplicate and mismatched ids, branch guards");
 }
}
