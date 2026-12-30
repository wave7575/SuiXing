package org.suixing.pocket;
import java.net.URI;
import java.util.concurrent.*;
import static org.suixing.pocket.Model.*;
class Integration {
 public static void main(String[] args)throws Exception{
   String host="http://127.0.0.1:"+Integer.parseInt(args[0]);CountDownLatch done=new CountDownLatch(12);
   Delivery sentOk=new Delivery("test-only","i1","test"),conflict=new Delivery("test-conflict","i1","still here");
   var rowsForSend=new java.util.ArrayList<Row>();
   Wire w=new Wire(); Wire.Login login=w.login(host,"dev_mock","testonly",false);
   assert login.code==201 && login.cookie.equals("mock=test") && login.secret.equals("mock-secret");
   w.connect(host,"dev_mock",login.cookie,event->{
     var payload=event.optJSONObject("payload");
     switch(str(event,"type")){
       case "user_message": (conflict.matches(payload)?conflict:sentOk).echo(rowsForSend.size());break;
       case "message_receipt":sentOk.receipt(payload,"a");assert sentOk.commit(rowsForSend,null);break;
       case "error":assert conflict.observeError(str(payload,"message"));break;
     }
     if(str(event,"type").equals("text_delta")&&str(event.optJSONObject("payload"),"text").equals("world"))done.countDown(); if(str(event,"type").equals("init"))w.ask("thread:list",obj("cwd","mock"),a->{
              assert a.optBoolean("ok");
       w.ask("pocket:history",obj("cwd","mock","threadId","a"),h->{
         assert h.optBoolean("ok");var rows=history(h);assert rows.size()==3&&rows.get(1).kind==IMAGE&&rows.get(0).text.equals("你好");
         w.ask("pocket:history",obj("cwd","mock","threadId","a","revision",str(h,"revision")),v->{assert v.optBoolean("unchanged")&&!v.has("rows");done.countDown();});
         w.ask("pocket:history",obj("cwd","mock","threadId","a","image",rows.get(1).text),im->{assert str(im,"url").startsWith("data:image/png;base64,iVBOR");done.countDown();});
       });
       w.ask("pocket:history",obj("cwd","mock","threadId","a","paged",true),h->{
         assert h.optBoolean("ok") && h.optInt("serverMs",-1)>=0 && h.optInt("rowBytes")>0;
         var recent=history(h);assert validWindow(h,5,5,recent.size())&&cursor(h)==3;
         String rev=str(h,"revision");
         w.ask("pocket:history",obj("cwd","mock","threadId","a","paged",true,"revision",rev,"before",cursor(h)),older->{
           var prev=history(older);assert str(older,"revision").equals(rev)&&validWindow(older,3,5,prev.size());
           prev.addAll(recent);assert prev.size()==5 && prev.get(4).text.equals("五");done.countDown();
         });
         w.ask("pocket:history",obj("cwd","mock","threadId","a","paged",true,"revision",rev,"known",5),r->{assert r.optBoolean("unchanged") && r.optInt("rowBytes")==0;done.countDown();});
         w.ask("pocket:history",obj("cwd","mock","threadId","a","paged",true,"revision","a".repeat(64),"known",4),r->{assert validDelta(r,4,history(r).size());done.countDown();});
       });
       var plan=new Controls.SendPlan("a","i1","mock","test-queue",0,0);
       var probe=plan.probe();
       w.ask("pocket:handoff",probe,held->{
         assert plan.route(held,false).equals("queue");
         String req=java.util.UUID.randomUUID().toString();var queuedPayload=plan.takeQueue(req);
         assert queuedPayload!=null&&plan.takeQueue(req)==null;
         w.ask("pocket:queue",queuedPayload,queued->{
           assert Controls.queueAck(queued,"a","i1","mock",req).equals("queued");
           w.ask("pocket:history",obj("threadId","a","cwd","mock","paged",true,"checkId",req),result->{
             assert Controls.queueProgress(result,"a",req).equals("ended");done.countDown();
           });
         });
         w.ask("pocket:handoff",probe,200,timeout->{
           var lost=new Controls.SendPlan("a","i1","mock","test-queue",0,0);
           assert lost.route(timeout,false).equals("timeout")&&lost.takeQueue(req)==null;
           w.ask("pocket:handoff",probe,okAck->{
             var direct=new Controls.SendPlan("a","i1","mock","test-queue",0,0);
             assert direct.route(okAck,false).equals("acquired")&&direct.takeQueue(req)==null;done.countDown();
           });
         });
       });
       w.ask("thread:history",obj("threadId","a"),h->{assert history(h).get(0).text.equals("hello");done.countDown(); w.ask("thread:select",obj("threadId","a","cwd","mock"),selected->{assert selected.optBoolean("ok");w.ask("user:message",obj("text","test","threadId","a","instanceId",str(selected,"instanceId"),"clientRequestId","test-only"),sent->{
         assert sent.optBoolean("ok")&&sentOk.ack(sent,"a")==Delivery.State.ACCEPTED&&!sentOk.commit(rowsForSend,null);done.countDown();
         w.ask("user:message",obj("text",conflict.text,"threadId","a","instanceId","i1","clientRequestId",conflict.id),bad->{
           assert conflict.ack(bad,"a")==Delivery.State.REJECTED&&conflict.failure().equals(Delivery.CONFLICT);
           assert !conflict.commit(rowsForSend,null)&&rowsForSend.size()==1;done.countDown();
           w.ask("session:fork",obj("threadId","a","instanceId","i1","ephemeral",false),branch->{
             assert Delivery.validFork(branch,"mock","a","i1");done.countDown();
           });
         });
       });});});
     });
   },()->{});
   boolean ok=done.await(8,TimeUnit.SECONDS);w.close();assert ok;System.out.println("PASS: mock login, Socket.IO, init, thread:list thread:history, select, send & reply, one-tap queue -> matching history receipt, lost ack vs acquired, active-writer rejection, explicit fork, compact sync, unchanged revision, lazy image, paged history & delta");System.exit(0);
 }
}
