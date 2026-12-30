package org.suixing.pocket;
import java.util.*;
import org.json.*;
import static org.suixing.pocket.Model.*;

/** Pure protocol checks. Never infer a target from a title or a position in the list. */
final class Controls {
 static String suffix(String id){return id.substring(Math.max(0,id.length()-8));}
 static String branch(String title,String id){return "手机分支 · "+cut(title,36)+" · "+suffix(id);}
 static boolean ack(JSONObject a,String id){return !id.isEmpty()&&a.optBoolean("ok")&&id.equals(str(a,"threadId"));}
 static String handoff(JSONObject a,String thread,String instance,String cwd,String action){
   if(!a.optBoolean("ok")&&a.optBoolean("ackTimeout"))return "timeout";
   if(!ack(a,thread)||instance.isEmpty()||!instance.equals(str(a,"instanceId"))||cwd.isEmpty()||!cwd.equals(str(a,"cwd"))||!action.equals(str(a,"action")))return "unknown";
   String state=str(a,"state");
   if("busy".equals(state))return state;
   if("acquire".equals(action)&&("held".equals(state)||"acquired".equals(state)))return state;
   if("release".equals(action)&&("released".equals(state)||"notHeld".equals(state)))return state;
   return "unknown";
 }
 static String queueAck(JSONObject a,String id,String instance,String cwd,String request){
   if(!ack(a,id)||instance.isEmpty()||!instance.equals(str(a,"instanceId"))||cwd.isEmpty()||!cwd.equals(str(a,"cwd"))||request.isEmpty()||!request.equals(str(a,"requestId")))return "unknown";
   String result=str(a,"state");return "queued".equals(result)||"rejected".equals(result)?result:"unknown";
 }
 static String queueProgress(JSONObject a,String id,String request){
   if(!ack(a,id)||request.isEmpty()||!request.equals(str(a,"checkId")))return "";
   String state=str(a,"queueState");return "seen".equals(state)||"ended".equals(state)||"aborted".equals(state)?state:"";
 }
 // One tap authorizes at most one write. A probe never carries the draft.
 static final class SendPlan {
   final String id,target,dir,text;final int photoVersion,edits;
   private boolean used;private String grant;
   SendPlan(String id,String target,String dir,String text,int photoVersion,int edits){
     this.id=id;this.target=target;this.dir=dir;this.text=text;this.photoVersion=photoVersion;this.edits=edits;
   }
   boolean matches(String thread,String instance,String cwd,String draft,int image,int changes){
     return id.equals(thread)&&target.equals(instance)&&dir.equals(cwd)&&text.equals(draft)&&photoVersion==image&&edits==changes;
   }
   JSONObject probe(){return obj("threadId",id,"instanceId",target,"cwd",dir,"action","acquire");}
   String route(JSONObject a,boolean image){
     if(used)return "consumed";
     used=true;
     String state=handoff(a,id,target,dir,"acquire");
     if(!"held".equals(state))return state;
     if(image||text.isEmpty()||text.length()>4000||text.indexOf(0)>=0)return "unsupported";
     if(a.optBoolean("queueDisabled"))return "disabled";
     Object ticket=a.opt("queueTicket");
     if(!(ticket instanceof String)||!((String)ticket).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))return "unknown";
     grant=(String)ticket;return "queue";
   }
   JSONObject takeQueue(String request){
     if(grant==null)return null;
     String ticket=grant;grant=null;
     return obj("instanceId",target,"threadId",id,"cwd",dir,"requestId",request,"queueTicket",ticket,"confirmDesktop",true,"text",text);
   }
 }
 static String index(List<String> dirs,Collection<Chat> chats){
   JSONArray blocks=new JSONArray();
   for(String dir:dirs){JSONArray rows=new JSONArray();
     for(Chat c:chats)if(dir.equals(c.cwd))rows.put(obj("id",c.id,"title",cut(c.name,180),"lastUsedAt",c.time));
     blocks.put(obj("dir",dir,"threads",rows));
   }return blocks.toString();
 }
 static void restoreIndex(String raw,List<String> dirs,Map<String,Chat> dst)throws JSONException{
   JSONArray blocks=new JSONArray(raw);
   for(int i=0;i<blocks.length();i++){
     JSONObject b=blocks.optJSONObject(i);String d=str(b,"dir");if(d.isEmpty()||b.optJSONArray("threads")==null)continue;
     if(!dirs.contains(d))dirs.add(d);merge(dst,d,b.optJSONArray("threads"));
   }
 }
 // Only a valid first page can replace this particular workspace. Other directories may still be offline.
 static boolean replace(Map<String,Chat> dst,String dir,JSONObject a){
   JSONArray rows=a.optJSONArray("threads");if(!a.optBoolean("ok")||rows==null)return false;
   Map<String,Chat> fresh=new LinkedHashMap<>();merge(fresh,dir,rows);
   if(rows.length()>0&&fresh.isEmpty())return false;
   Iterator<Chat> it=dst.values().iterator();while(it.hasNext())if(dir.equals(it.next().cwd))it.remove();
   merge(dst,dir,rows);return true;
 }
 static boolean targets(JSONObject n,String instance,String thread,String turn){
   if(n==null||instance.isEmpty()||thread.isEmpty()||str(n,"needId").isEmpty())return false;
   JSONObject t=n.optJSONObject("target"),p=n.optJSONObject("payload");
   if(t==null||p==null||!instance.equals(str(t,"instanceId"))||!thread.equals(str(t,"threadId"))||(!turn.isEmpty()&&!turn.equals(str(t,"turnId"))))return false;
   Object id=t.opt("requestId");if(!(id instanceof Number)&&(!(id instanceof String)||id.toString().isEmpty()))return false;
   if(p.has("approvalId")&&!id.equals(p.opt("approvalId")))return false;
   for(String k:new String[]{"threadId","turnId","itemId"})if(str(t,k).isEmpty()||!str(t,k).equals(str(p,k)))return false;
   return "pending".equals(str(n,"state"))||"unknown".equals(str(n,"state"));
 }
 static boolean blocksArchive(JSONArray needs,String id){
   if(needs==null||id.isEmpty())return true;
   for(int i=0;i<needs.length();i++){
     JSONObject n=needs.optJSONObject(i);if(n==null||n.optJSONObject("target")==null||id.equals(str(n.optJSONObject("target"),"threadId")))return true;
   }return false;
 }
 static boolean offers(JSONObject n,String decision){
   if(!"pending".equals(str(n,"state"))||!"approval".equals(str(n,"kind")))return false;
   JSONObject p=n.optJSONObject("payload");JSONArray a=p==null?null:p.optJSONArray("availableDecisions");
   if(a!=null)for(int i=0;i<a.length();i++)if(decision.equals(a.opt(i)))return true;
   return false;
 }
 static boolean canAllow(JSONObject n){
   if(!offers(n,"accept"))return false;
   JSONObject p=n.optJSONObject("payload");String k=str(p,"kind");
   if(p.toString().contains("(truncated)"))return false;
   if("item/commandExecution/requestApproval".equals(k))return !str(p,"command").trim().isEmpty()&&!str(p,"cwd").trim().isEmpty();
   if("item/permissions/requestApproval".equals(k))return p.optJSONObject("permissions")!=null&&p.optJSONObject("permissions").length()>0;
   if(!"item/fileChange/requestApproval".equals(k))return false;
   JSONArray changes=p.optJSONArray("changes");if(changes==null||changes.length()==0)return false;
   for(int i=0;i<changes.length();i++){JSONObject c=changes.optJSONObject(i);if(str(c,"path").isEmpty()||str(c,"diff").isEmpty())return false;}
   return true;
 }
 static JSONObject decision(JSONObject n,String instance,String thread,String turn,String choice){
   if(!targets(n,instance,thread,turn)||!offers(n,choice))return null;
   if("accept".equals(choice)?!canAllow(n):!("decline".equals(choice)||"cancel".equals(choice)))return null;
   JSONObject t=n.optJSONObject("target");return obj("needId",str(n,"needId"),"instanceId",instance,"threadId",thread,
     "turnId",str(t,"turnId"),"itemId",str(t,"itemId"),"approvalId",t.opt("requestId"),"decision",choice);
 }
 static JSONObject interrupt(String instance,String thread,String turn){
   if(instance.isEmpty()||thread.isEmpty()||turn.isEmpty())return null;
   return obj("instanceId",instance,"threadId",thread,"turnId",turn);
 }
 static String details(JSONObject n){
   JSONObject p=n.optJSONObject("payload");StringBuilder b=new StringBuilder();
   String[][] keys={{"reason","原因"},{"cwd","执行目录"},{"command","命令"},{"grantRoot","授权目录"},{"permissions","本轮权限"},{"changes","文件变更"},{"questions","问题"}};
   for(String[] pair:keys){String x=str(p,pair[0]);if(!x.isEmpty())b.append("\n\n").append(pair[1]).append("\n").append(x);}
   if(!canAllow(n))b.append("\n\n此请求无法在手机上安全批准。可拒绝或停止本轮。");
   return b.toString();
 }
 static String failure(JSONObject p){
   String s=(str(p,"outputSummary")+str(p,"aggregatedOutput")).toLowerCase(Locale.ROOT);
   String why=s.contains("拒绝访问")||s.contains("权限不足")||s.contains("permission denied")||s.contains("access is denied")||s.contains("access denied")?"权限不足":
     s.contains("timed out")||s.contains("timeout")||s.contains("超时")?"执行超时":
     s.contains("not found")||s.contains("找不到")||s.contains("未找到")?"找不到命令或文件":
     "declined".equals(str(p,"status"))?"未获批准":"执行未成功";
   return "工具失败 · "+why+(p.opt("exitCode") instanceof Number?"（退出码 "+p.optInt("exitCode")+"）":"");
 }
}
