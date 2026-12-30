package org.suixing.pocket;
import java.util.*;
import org.json.*;
import static org.suixing.pocket.Model.*;

// user_message is a preview, not a receipt. Only a matching receipt/ack commits the draft.
final class Delivery {
 enum State { WAIT, QUEUED, ACCEPTED, REJECTED, UNKNOWN }
 static final String UNCERTAIN="发送结果未确认。请先刷新历史，避免重复发送。";
 static final String CONFLICT="未发送 · 原会话已被占用，点此查看选项。";
 final String id,instance,text;
 private int at=-1;
 private boolean committed;
 String detail="";
 State state=State.WAIT;
 Delivery(String id,String instance,String text){this.id=id;this.instance=instance;this.text=text;}
 boolean active(){return state==State.WAIT||state==State.QUEUED;}
 boolean matches(JSONObject p){return id.equals(str(p,"clientRequestId"));}
 static boolean writer(String s){return s.toLowerCase(Locale.ROOT).contains("already has an active writer");}
 boolean observeError(String s){
   if(!active()||at<0||!(writer(s)||s.startsWith("turn/start")||s.startsWith("turn/steer")))return false;
   detail=s;return true;
 }
 void echo(int size){if(active()&&at<0)at=size;}
 boolean boundary(int size){return active()&&at==size;}
 private boolean target(JSONObject p,String thread){
   String i=str(p,"instanceId"),t=str(p,"threadId");
   return (i.isEmpty()||instance.equals(i))&&(t.isEmpty()||thread.isEmpty()||thread.equals(t));
 }
 State receipt(JSONObject r,String thread){
   if(!active()||!matches(r)||!target(r,thread))return state;
   switch(str(r,"state")){
    case "submitted":case "steered":state=State.ACCEPTED;break;
    case "queued":state=State.QUEUED;break;
    case "rejected":state=State.REJECTED;break;
   }return state;
 }
 State ack(JSONObject a,String thread){
   if(!active())return state;
   if(!target(a,thread))return state=State.UNKNOWN;
   if(!a.optBoolean("ok")){
     String error=str(a,"error");if(detail.isEmpty())detail=error;
     return state=writer(detail)||(!str(a,"errorCode").isEmpty()&&!a.optBoolean("resultUnknown")&&!str(a,"errorCode").equals("dispatch_failed"))?State.REJECTED:State.UNKNOWN;
   }
   JSONObject r=a.optJSONObject("receipt");
   if(r==null)return state=State.ACCEPTED; // legacy ack, correlated by Socket.IO
   if(!matches(r)||!target(r,thread))return state=State.UNKNOWN;
   return receipt(r,thread)==State.WAIT?(state=State.UNKNOWN):state;
 }
 String failure(){
   if(writer(detail))return CONFLICT;
   if(state==State.UNKNOWN)return UNCERTAIN;
   return "未发送 · "+(detail.isEmpty()?"请求被拒绝，请检查后重试。":cut(detail,160));
 }
 boolean commit(List<Row> rows,String photoUrl){
   if(committed||state!=State.ACCEPTED)return false;
   committed=true;int index=at<0?rows.size():Math.min(at,rows.size());
   if(photoUrl!=null)rows.add(index++,new Row(IMAGE,photoUrl));
   if(!text.isEmpty())rows.add(index,new Row(USER,text));return true;
 }
 static boolean validFork(JSONObject a,String cwd,String thread,String instance){
   String id=str(a,"threadId"),iid=str(a,"instanceId");
   return a.optBoolean("ok")&&!thread.isEmpty()&&!id.isEmpty()&&!thread.equals(id)&&!iid.isEmpty()&&!instance.equals(iid)
      &&cwd.equals(str(a,"cwd"))&&(!a.has("sessionId")||id.equals(str(a,"sessionId")));
 }
}
