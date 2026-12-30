package org.suixing.pocket;
import java.util.*;
import org.json.*;

final class Model {
 // Accept only the canonical HTTPS address shown by Tailscale Serve.
 static boolean validOrigin(String origin){
   String label="[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
   return origin!=null && origin.matches("https://"+label+"[.]"+label+"[.]ts[.]net");
 }
 static final class Pairing {
   final String origin,token;
   Pairing(String origin,String token){this.origin=origin;this.token=token;}
 }
 static Pairing enrollment(String raw){
   if(raw==null || raw.length()>256)return null;
   int i=raw.indexOf("/?token=");
   if(i<0 || !validOrigin(raw.substring(0,i)))return null;
   String token=raw.substring(i+8);
   return token.matches("[A-Za-z0-9_-]{32,100}")?new Pairing(raw.substring(0,i),token):null;
 }
 static JSONObject obj(Object... pairs){
   JSONObject o=new JSONObject();try{for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return o;
 }
 static String str(JSONObject o,String k){return o==null||o.isNull(k)?"":o.optString(k,"");}
 static String label(String dir){return dir.substring(Math.max(dir.lastIndexOf('/'),dir.lastIndexOf('\\'))+1);}
 static class Chat {
   final String id,cwd,name;final long time;
   Chat(String id,String cwd,String name,long time){this.id=id;this.cwd=cwd;this.name=name;this.time=time;}
 }
 static void merge(Map<String,Chat> dst,String cwd,JSONArray a){
   if(a==null)return;
   for(int i=0;i<a.length();i++){
     JSONObject o=a.optJSONObject(i);String id=str(o,"id");if(id.isEmpty())continue;
     long t=o.optLong("lastUsedAt",0); Chat old=dst.get(id);
     if(old!=null&&old.time>=t)continue;
     String title=str(o,"title").trim();if(title.isEmpty())title="未命名";
     dst.put(id,new Chat(id,cwd,title,t));
   }
 }
 static final int USER=1,BOT=2,TOOLS=3,IMAGE=4,INFO=5;
 static class Row {
   final int kind;String text;int count=1;Boolean expanded;
   Row(int k,String t){kind=k;text=t;}
 }
 static void add(List<Row> rows,int k,String text){
   if(text==null||text.isEmpty())return;
   if(k==TOOLS&&!rows.isEmpty()){
     Row last=rows.get(rows.size()-1);if(last.kind==TOOLS){last.count++;if(last.text.length()<6000)last.text+="\n\n"+cut(text,1400);return;}
   }
   rows.add(new Row(k,k==TOOLS?cut(text,1400):text));
 }
 static String cut(String s,int limit){return s.length()<=limit?s:s.substring(0,limit)+"…";}
 static void image(List<Row> rows,String url){
   if(url.length()>8*1024*1024){add(rows,INFO,"图片较大，请在电脑端查看");return;}
   String head=cut(url,40).toLowerCase(Locale.ROOT);
   if(head.startsWith("data:image/png;base64,")||head.startsWith("data:image/jpeg;base64,")||head.startsWith("data:image/webp;base64,")||head.startsWith("data:image/gif;base64,"))add(rows,IMAGE,url);
   else add(rows,INFO,"图片未随会话传回，请在电脑端查看");
 }
 static boolean reference(String s){return s!=null&&s.length()==64&&s.matches("[0-9a-f]{64}");}
 // A cached suffix covers [before, before + rows.size()) in one revision.
 static int cursor(JSONObject data){return data==null?0:Math.max(0,data.optInt("before",0));}
 static boolean validWindow(JSONObject data,int end,int total,int length){
   int first=data.optInt("before",-1);
   return first>=0 && total>0 && total<=20000 && data.optInt("total",-1)==total &&
          end<=total && length>0 && first==end-length && reference(str(data,"revision"));
 }
 static boolean validDelta(JSONObject data,int known,int length){
   int total=data.optInt("total",-1);
   return known>0 && data.optInt("appendAt",-1)==known && length>0 && total==known+length &&
          total<=20000 && reference(str(data,"revision"));
 }
 static JSONObject snapshot(List<Row> rows,String rev){return snapshot(rows,rev,0);}
 static JSONObject snapshot(List<Row> rows,String rev,int before){
   JSONArray items=new JSONArray();int first=0,size=0;
   for(int i=rows.size()-1;i>=0;i--){Row row=rows.get(i);size+=row.text.length();if(size>1500000||rows.size()-i>4000){first=i+1;break;}}
   if(first>0&&rev.isEmpty())items.put(new JSONArray().put(INFO).put("仅显示最近缓存，联网后同步更早消息"));
   for(int i=first;i<rows.size();i++){Row r=rows.get(i);items.put(new JSONArray().put(r.kind).put(r.text).put(r.count));}
   return obj("rows",items,"revision",rev,"before",before+first);
 }
 static ArrayList<Row> history(JSONObject ack){
   JSONArray compact=ack.optJSONArray("rows");
   if(compact!=null){
     ArrayList<Row> out=new ArrayList<>();
     for(int i=0;i<compact.length();i++){
       JSONArray a=compact.optJSONArray(i);if(a==null)continue;
       int kind=a.optInt(0);String value=a.optString(1,"");if(kind<USER||kind>INFO||value.isEmpty())continue;
       if(kind==IMAGE&&!reference(value)){image(out,value);continue;}
       if(kind==TOOLS)value=value.replace("终端 · failed","终端 · 执行失败（历史未附错误详情）").replace("终端 · declined","终端 · 未获批准");
       Row r=new Row(kind,value);r.count=Math.max(1,a.optInt(2,1));out.add(r);
     }return out;
   }
   ArrayList<Row> rows=new ArrayList<>();JSONObject thread=ack.optJSONObject("thread");JSONArray turns=thread==null?null:thread.optJSONArray("turns");
   if(turns!=null)for(int i=0;i<turns.length();i++){
     JSONObject turn=turns.optJSONObject(i);JSONArray items=turn==null?null:turn.optJSONArray("items");if(items==null)continue;
     for(int j=0;j<items.length();j++){
       JSONObject item=items.optJSONObject(j);String type=str(item,"type");
       switch(type){
         case "userMessage":{
           JSONArray parts=item.optJSONArray("content");if(parts==null)break;
           for(int p=0;p<parts.length();p++){
             JSONObject part=parts.optJSONObject(p);String k=str(part,"type");
             if(k.equals("text"))add(rows,USER,str(part,"text").trim());
             if(k.equals("image")||k.equals("localImage")||k.equals("local_image")||k.equals("input_image"))image(rows,part.has("url")?str(part,"url"):str(part,"image_url"));
             if(k.equals("mention")||k.equals("skill"))add(rows,USER,"@"+str(part,"name"));
           }break;
         }
         case "agentMessage":add(rows,BOT,str(item,"text"));break;
         case "commandExecution":add(rows,TOOLS,"终端 · "+str(item,"command")+"\n"+("failed".equals(str(item,"status"))?Controls.failure(item):cut(str(item,"aggregatedOutput"),1000)));break;
         case "fileChange":add(rows,TOOLS,"修改文件 · "+cut(str(item,"changes"),1000));break;
         case "mcpToolCall":add(rows,TOOLS,str(item,"server")+" · "+str(item,"tool"));break;
         case "webSearch":add(rows,TOOLS,"搜索 · "+str(item,"query"));break;
         case "imageView":add(rows,INFO,"已在电脑端查看图片");break;
       }
     }
   }
   if(rows.isEmpty()){
     JSONArray a=ack.optJSONArray("messages");if(a!=null)for(int i=0;i<a.length();i++){
       JSONObject m=a.optJSONObject(i);String role=str(m,"role");if(role.equals("assistant")||role.equals("user"))add(rows,role.equals("user")?USER:BOT,str(m,"content"));
     }
   }
   return rows;
 }
 static int start(List<Row> rows,int messages){
   for(int i=rows.size()-1;i>=0;i--){int k=rows.get(i).kind;if((k==USER||k==BOT)&&--messages==0)return i;}
   return 0;
 }
}
