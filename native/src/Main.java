package org.suixing.pocket;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.util.Base64;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.io.*;
import org.json.*;
import static org.suixing.pocket.Model.*;

public final class Main extends Activity {
 final Handler ui=new Handler(Looper.getMainLooper());
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 final Wire wire=new Wire();
 static final ExecutorService disk=Executors.newSingleThreadExecutor();
 ReaderViews reader;TextView jump;boolean scrolling;int anchor;Row streaming;
 Store store;boolean compact,paged,olderPending,revealPending,tapPending;int olderTicket;
 long openedAt;int reconnects;String cacheStat="—",syncStat="—",paintStat="—",olderStat="—";
 static long clock(){return SystemClock.elapsedRealtime();}
 void measureOpen(boolean cached){
   openedAt=clock();cacheStat=thread.isEmpty()?"新对话":cached?"内存命中":"检查中";paintStat=syncStat=olderStat="—";
 }
 void measureFrame(){
   if(!page.loaded||!paintStat.equals("—"))return;
   final long start=openedAt;final Feed target=feed;
   list.postOnAnimation(()->{if(alive&&feed==target&&openedAt==start)list.postOnAnimation(()->{
     if(alive&&feed==target&&openedAt==start&&paintStat.equals("—"))paintStat=(clock()-start)+" ms";
   });});
 }
 void diagnostics(){
   String msg="缓存："+cacheStat+"\n首屏约："+paintStat+"\n同步："+syncStat+"\n更早记录："+olderStat+
     "\n图片命中：内存 "+memoryHits+" · 磁盘 "+diskHits+"\n图片请求："+photoRequests+" · 写入失败："+photoWriteErrors+
     "\n最近读图（不含内存）："+photoStat+
     "\n本次运行断线："+reconnects+" 次\n\n"+(paged?"按轮分页":"兼容模式")+" · 已加载 "+page.rows.size()+" 条，前面还有 "+page.before+" 条\n仅本机内存统计，不记录聊天正文。";
   new AlertDialog.Builder(this).setTitle("读取诊断").setMessage(msg).setPositiveButton("完成",null).show();
 }
 int cacheEpoch,refreshVersion=-1;long pausedAt;
 static final ExecutorService photoDisk=Executors.newSingleThreadExecutor();
 final PhotoQueue<Picture> pictures=new PhotoQueue<>();
 final android.util.LruCache<String,Long> failedPhotos=new android.util.LruCache<>(32);
 boolean manualPhotos;
 Store photoStore;int memoryHits,diskHits,photoRequests,photoWriteErrors;String photoStat="—";
 SharedPreferences prefs; FrameLayout root; LinearLayout shell,panel; Scanner camera;
 boolean dark,alive=true,foreground,online,connecting,ready,busy,sending,loading,fold,failed;
 int bg,ink,dim,sub,tint,blue,line,epoch,version,retry,dirVersion;
 String origin="",device,enroll,instance="",cwd="",thread="",name="新对话",sessionStatus="";
 Delivery pending;boolean forking;TextView notice,handoffButton;
 boolean handoffEnabled;int handoffTicket;String moving="";
 final LinkedHashSet<String> sentIds=new LinkedHashSet<>();
 long until,lastList;boolean scheduled;JSONObject photo;String photoUrl; int photoVersion;
 final ArrayList<String> dirs=new ArrayList<>();final Set<String> collapsed=new HashSet<>();
 final LinkedHashMap<String,Chat> all=new LinkedHashMap<>(); final HashMap<String,String> cursors=new HashMap<>();
 final LinkedHashMap<String,Page> cache=new LinkedHashMap<>(8,.75f,true);
 final android.util.LruCache<String,Bitmap> thumbs=new android.util.LruCache<String,Bitmap>((int)Math.min(24576,Math.max(8192,Runtime.getRuntime().maxMemory()/1024/8))){protected int sizeOf(String k,Bitmap b){return Math.max(1,b.getByteCount()/1024);}};
 Page page=new Page();TextView title,status,send,attachment;EditText input;ListView list;Feed feed;LinearLayout drawer; ScrollView folders;
 static class Page{ArrayList<Row> rows=new ArrayList<>();int limit=24,pos=-1,offset,before,savedFirst=-1;boolean loaded,restoring;String revision="";long fetched;String draft="",hint="";String tracking="",queueNote="";boolean newBranch;JSONObject draftImage;int edits;}
 int dp(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
 int tone(int l,int d){return dark?d:l;}
 LinearLayout box(boolean vertical){LinearLayout b=new LinearLayout(this);b.setOrientation(vertical?1:0);b.setGravity(vertical?Gravity.START:Gravity.CENTER_VERTICAL);return b;}
 LinearLayout.LayoutParams lp(int w,int h,float weight){return new LinearLayout.LayoutParams(w,h,weight);}
 void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
 GradientDrawable shape(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
 TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
 TextView action(String s,String desc,Runnable fn){TextView t=text(s,16,ink,false);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(46));t.setMinWidth(dp(46));pad(t,8,5);t.setContentDescription(desc);t.setFocusable(true);t.setOnClickListener(v->fn.run());return t;}
 TextView button(String caption,Runnable fn){TextView t=action(caption,caption,fn);t.setBackground(shape(ink,25));t.setTextColor(bg);pad(t,22,9);return t;}
 void rule(LinearLayout parent){View v=new View(this);v.setBackgroundColor(line);parent.addView(v,-1,dp(1));}
 void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
 void secure(boolean enabled){if(enabled)getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);}
 protected void onCreate(Bundle saved){super.onCreate(saved);
   prefs=getSharedPreferences("native",0);fold=prefs.getBoolean("fold",true);dark=(getResources().getConfiguration().uiMode&48)==32;
   bg=tone(0xfffcfdfd,0xff13181b);ink=tone(0xff182628,0xffedf4f4);dim=tone(0xff556567,0xffacbabc);
   sub=tone(0xffeff4f4,0xff20282c);line=tone(0xffdae5e4,0xff344044);
   blue=tone(0xff006d60,0xff73dfc5);tint=tone(0xffdff4ee,0xff193e38);
   root=new FrameLayout(this);root.setBackgroundColor(bg);setContentView(root);secure(true);
   Window w=getWindow();w.setStatusBarColor(bg);w.setNavigationBarColor(bg);
   if(Build.VERSION.SDK_INT>=30){w.setDecorFitsSystemWindows(false);root.setOnApplyWindowInsetsListener((v,insets)->{
     android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(i.left,i.top,i.right,i.bottom);return insets;});
     int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
     w.getInsetsController().setSystemBarsAppearance(dark?0:mask,mask);
   }else w.getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
   reader=new ReaderViews(this);
   photoStore=Store.pictures(getNoBackupFilesDir(),Vault::cacheKey);
   store=new Store(new File(getNoBackupFilesDir(),"recent-v2"),Vault::cacheKey);
   origin=prefs.getString("origin","");device=prefs.getString("id","");if(device.isEmpty()||!validOrigin(origin))welcome("在电脑运行 node suixing.mjs pair，\n扫描配对码连接你的电脑。",false);else {restoreLast();login();}
 }
 String scope(){return Store.scope(origin,device,cwd,thread);}
 void restoreLast(){
   if(!prefs.contains("pair"))return;loadIndex();
   String id=prefs.getString("thread",""),dir=prefs.getString("cwd","");if(dir.isEmpty())return;
   if(id.isEmpty()){cwd=dir;dirs.add(dir);buildChat();showPage();return;}
   thread=id;cwd=dir;name=prefs.getString("title","上次对话");dirs.add(dir);all.put(id,new Chat(id,dir,name,0));cache.put(scope(),page);measureOpen(false);buildChat();showPage();restore(page);
 }
 void restore(Page target){
   if(target.loaded||thread.isEmpty()||target.restoring)return;String key=scope();int gen=cacheEpoch;target.restoring=true;long began=clock();
   disk.execute(()->{
     JSONObject data=null;ArrayList<Row> parsed=null;
     try{String raw=store.get(key);if(raw!=null){data=new JSONObject(raw);parsed=history(data);}}catch(Exception ignored){}
     final ArrayList<Row> rows=parsed;final String revision=str(data,"revision");final int before=cursor(data);
     ui.post(()->{
       target.restoring=false;
       if(!alive||gen!=cacheEpoch||shell==null||target!=page||!key.equals(scope()))return;
       boolean hit=rows!=null&&!rows.isEmpty();
       cacheStat=(hit?"磁盘命中":"磁盘未命中")+" · "+(clock()-began)+" ms";
       if(hit&&target.loaded&&target.edits==0&&!revision.isEmpty()&&revision.equals(target.revision)&&before<target.before&&before+rows.size()==target.before+target.rows.size()){
         // A delayed disk read may contain more of exactly the same revision.
         cancelOlder();int count=target.before-before;target.rows.addAll(0,rows.subList(0,count));feed.first+=count;target.before=before;persist();
       }else if(!target.loaded&&target.edits==0&&hit){
         target.before=before;
         target.rows=rows;target.loaded=true;target.revision=revision;showPage();update(null);
       }
       if(online&&loading&&compact&&(!page.newBranch||ready))startRefresh(version);
     });
   });
 }
 void persist(){
   if(thread.isEmpty()||!page.loaded||page.rows.isEmpty())return;
   String key=scope(),rev=page.revision;int before=page.before;ArrayList<Row> copy=new ArrayList<>();
   for(Row r:page.rows){Row p=new Row(r.kind,r.text);p.count=r.count;copy.add(p);}
   disk.execute(()->{try{store.put(key,snapshot(copy,rev,before).toString());}catch(Exception ignored){}});
 }
 void clearLocal(){
   cancelHandoff();
   clearControl();waitingIds.clear();activeIds.clear();confirmAfterOpen=null;archiving=renaming=false;syncing.clear();stale.clear();collapsed.clear();dirVersion++;
   sending=forking=false;pending=null;sentIds.clear();photoVersion++;photo=null;photoUrl=null;
   reader.clear();cacheEpoch++;version++;pictures.reset(true);failedPhotos.evictAll();thumbs.evictAll();cache.clear();all.clear();dirs.clear();cursors.clear();page=new Page();thread=cwd="";name="新对话";
   prefs.edit().remove("thread").remove("cwd").remove("title").apply();disk.execute(store::clear);photoDisk.execute(photoStore::clear);
 }
 void stopCamera(){if(camera!=null){camera.close();camera=null;}}
 void welcome(String hint,boolean again){
   stopCamera();secure(true);root.removeAllViews();shell=null;panel=null;settingsStatus=null;drawer=null;list=null;input=null;status=null;feed=null;
   LinearLayout b=box(true);b.setGravity(Gravity.CENTER);pad(b,20,15);ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.mark);b.addView(icon,dp(74),dp(74));
   TextView head=text("随行 · Suixing",25,ink,true);pad(head,0,14);b.addView(head);TextView m=text(hint,15,dim,false);m.setGravity(Gravity.CENTER);m.setLineSpacing(dp(4),1);pad(m,0,18);b.addView(m);
   if(again)b.addView(button("重新连接",this::login));
   if(!connecting)b.addView(again?action("重新扫码配对","重新扫码配对",this::scan):button("扫码配对",this::scan));
   if(!connecting&&device.isEmpty())b.addView(action("离线预览排版","离线预览排版",reader::preview));
   TextView small=text("原生测试版  2.1 Beta 5   ·   Tailscale 私网",12,dim,false);pad(small,0,20);b.addView(small);root.addView(b,-1,-1);
 }
 void scan(){
   if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},7);return;}
   epoch++;wire.close();enroll=null;retry=0;connecting=false;stopCamera();root.removeAllViews();LinearLayout b=box(true);b.setGravity(Gravity.CENTER);root.addView(b,-1,-1);
   TextView m=text("请扫描电脑上的私人配对码",17,ink,true);pad(m,0,22);b.addView(m);
   camera=new Scanner(this,raw->{if(camera==null||!alive)return;stopCamera();Pairing pair=enrollment(raw);if(pair==null){welcome(raw==null?"无法启动相机，请检查权限":"请扫随行的 Tailscale 私网配对码",false);return;}
     new AlertDialog.Builder(this).setTitle("确认连接这台电脑？")
       .setMessage(pair.origin+"\n\n请与自己的电脑核对完整地址。继续将清空本地会话缓存并重新配对。")
       .setNegativeButton("取消",(dialog,which)->welcome("已取消配对",false))
       .setOnCancelListener(dialog->welcome("已取消配对",false))
       .setPositiveButton("确认配对",(dialog,which)->{
         clearLocal();origin=pair.origin;device="dev_"+UUID.randomUUID();enroll=pair.token;
         until=SystemClock.elapsedRealtime()+300000;login();
       }).show();
   });
   b.addView(camera,lp(-1,0,1));b.addView(action("取消","取消",()->welcome("准备配对",false)));
 }
 public void onRequestPermissionsResult(int c,String[] p,int[] a){super.onRequestPermissionsResult(c,p,a);if(c==7){if(a.length>0&&a[0]==0)scan();else toast("扫码需要相机权限");}}
 void login(){
   if(!alive||connecting||camera!=null)return;
   if(enroll!=null&&SystemClock.elapsedRealtime()>until){enroll=null;welcome("配对已超时，请重新扫码",false);return;}
   int e=++epoch;wire.close();pictures.reset(true);online=ready=false;connecting=true;instance="";
   if(shell==null)welcome("正在连接电脑…",false);else {update("正在重连…");drawFolders();}
   String pairing=enroll,id=device,server=origin;
   worker.execute(()->{try{
     Wire.Login r=wire.login(server,id,pairing==null?Vault.read(prefs,server,id):pairing,pairing==null);
     if(!r.secret.isEmpty())Vault.save(prefs,server,id,r.secret);
     ui.post(()->{if(!alive||epoch!=e)return;
       if(r.code!=201){if(r.code!=401&&r.code!=403&&r.code!=429){lost(e);return;}connecting=false;enroll=null;epoch++;if(r.code!=429)clearLocal();welcome(r.code==429?"尝试次数过多，请稍后重试":"配对信息失效，请重新扫码",r.code==429);return;}
       if(!r.secret.isEmpty())enroll=null;
       wire.connect(server,id,r.cookie,ev->ui.post(()->{if(e==epoch&&alive)event(ev);}),()->ui.post(()->lost(e)));
       ui.postDelayed(()->{if(epoch==e&&connecting)lost(e);},22000);
     });
   }catch(Exception ex){ui.post(()->lost(e));}});
 }
 void lost(int e){
   if(epoch!=e||!alive)return;cancelHandoff();handoffEnabled=false;int next=++epoch;reconnects++;cancelOlder();wire.close();online=connecting=ready=loading=false;instance="";version++;pictures.reset(true);if(feed!=null&&page.loaded)feed.notifyDataSetChanged();
   finishStream();if(sending){page.hint=forking?"分支创建结果未知，请先刷新会话列表。":Delivery.UNCERTAIN;stash();}
   pending=null;sending=forking=busy=false;clearControl();waitingIds.clear();activeIds.clear();confirmAfterOpen=null;archiving=renaming=false;syncing.clear();dirVersion++;drawFolders();
   if(shell==null)welcome("未连上电脑，请检查 Tailscale 和电脑服务",true);else update("离线 · 点此重连");
   int delay=Math.min(30,2<<Math.min(retry++,4));ui.postDelayed(()->{if(foreground&&epoch==next&&retry<=5)login();},delay*1000);
 }
 void initialized(JSONObject p){
   JSONArray arr=p.optJSONArray("workDirs");if(online||arr==null||arr.length()==0)return;
   handoffEnabled=p.optJSONObject("versions")!=null&&p.optJSONObject("versions").optInt("pocketHandoff")==1;
   compact=p.optJSONObject("versions")!=null&&p.optJSONObject("versions").optInt("pocket")>=2;paged=compact&&p.optJSONObject("versions").optInt("pocket")>=3;connecting=false;online=true;retry=0;dirs.clear();for(int i=0;i<arr.length();i++){String d=arr.optString(i);if(!d.isEmpty()&&!dirs.contains(d))dirs.add(d);}if(dirs.isEmpty()){lost(epoch);return;}
   if(enroll!=null){String token=enroll,id=device,server=origin;enroll=null;
     worker.execute(()->{try{Wire.Login r=wire.login(server,id,token,false);if(r.secret.isEmpty())throw new IOException();Vault.save(prefs,server,id,r.secret);}catch(Exception ex){ui.post(()->{if(alive)toast("配对未保存，下次打开需重新扫码");});}});
   }
   boolean fresh=shell==null;if(fresh){version=0;page=new Page();cache.clear();cwd=prefs.getString("cwd",dirs.get(0));thread=prefs.getString("thread","");name=prefs.getString("title","上次对话");buildChat();}
   if(!dirs.contains(cwd)){String first=dirs.get(0);ArrayList<String> allowed=new ArrayList<>(dirs);clearLocal();dirs.addAll(allowed);cwd=first;fresh=true;version=0;showPage();}
   if(!thread.isEmpty()||!fresh)choose(new Chat(thread,cwd,name,0),true);else {showPage();update("同步工作区…");}
   browse();
 }
 void event(JSONObject ev){
   String type=str(ev,"type");JSONObject p=ev.optJSONObject("payload");if(p==null)return;
   if(type.equals("device_status")){
     String state=str(p,"status");if(state.equals("pending")){
       connecting=false;retry=0;int e=epoch;clearLocal();welcome("请在电脑的随行安装目录中运行\n\nnode suixing.mjs approve "+device.substring(device.length()-8)+"\n\n等待你在电脑上确认…",false);
       ui.postDelayed(()->{if(!online&&epoch==e){epoch++;wire.close();enroll=null;welcome("配对超时，请重新扫码",false);}},300000);
     }else if(!state.equals("approved")){epoch++;online=connecting=false;wire.close();enroll=null;clearLocal();welcome("此设备未获授权，请重新配对",false);}return;
   }
   if(type.equals("init")&&!online){initialized(p);return;}
   if(online&&"thread_status".equals(type)){
     trackActivity(str(p,"threadId"),p);if(instance.isEmpty()||!instance.equals(str(ev,"instanceId")))return;
   }
   if(online&&"needs_you_changed".equals(type)){
     JSONObject n=p.optJSONObject("need");if(n!=null&&need!=null&&str(n,"needId").equals(str(need,"needId"))&&!"pending".equals(str(n,"state"))){showNeed(null);update(null);}
     syncNeeds();return;
   }
   if(!online||instance.isEmpty()||!instance.equals(str(ev,"instanceId")))return;
   String sid=str(ev,"sessionId");if(!sid.isEmpty()&&!thread.isEmpty()&&!sid.equals(thread))return;
   if(thread.isEmpty()&&!sid.isEmpty())bind(sid);
   switch(type){
    case "user_message":{
      String id=str(p,"clientRequestId");
      if(sentIds.contains(id)){
        if(pending!=null&&pending.matches(p)){pending.echo(page.rows.size());busy=true;}
        break;
      }
      String message=str(p,"text");if(p.optJSONArray("attachments")!=null)add(page.rows,INFO,"已发送附件");
      add(page.rows,USER,message);if(thread.isEmpty()||name.equals("新对话"))name=cut(message.isEmpty()?"图片对话":message,45);
      busy=true;changed(true);break;}
    case "message_receipt":{
      if(pending==null||!pending.matches(p))return;
      pending.receipt(p,thread);settle(str(p,"threadId"));break;}
    case "text_delta":{
      String delta=str(p,"text");int n=page.rows.size();if(n>0&&(pending==null||!pending.boundary(n))&&page.rows.get(n-1).kind==BOT)page.rows.get(n-1).text+=delta;else add(page.rows,BOT,delta);streaming=page.rows.isEmpty()?null:page.rows.get(page.rows.size()-1);busy=true;changed(false);break;}
    case "tool_use":{
      streaming=null;String tool=str(p,"name")+" · "+str(p,"inputSummary");
      if(pending!=null&&pending.boundary(page.rows.size()))page.rows.add(new Row(TOOLS,cut(tool,1400)));else add(page.rows,TOOLS,tool);
      changed(false);break;}
    case "tool_result":if(!p.optBoolean("ok",true)){add(page.rows,INFO,Controls.failure(p));changed(false);}break;
    case "system":if(p.optBoolean("isError")&&str(p,"message").contains("turn/interrupt")){uncertainStop=true;add(page.rows,INFO,"电脑已重置本地状态，但上游未确认停止。请核对后再发消息。");changed(false);}break;
    case "status":readStatus(p);if(confirmAfterOpen!=null&&"thread_select".equals(str(p,"reason"))){Chat c=confirmAfterOpen;confirmAfterOpen=null;confirmArchive(c);}break;
    case "result":finishStream();clearControl();statusSeen=true;busy=false;page.fetched=SystemClock.elapsedRealtime();page.loaded=true;remember();persist();break;
    case "error":{
      String error=str(p,"message");
      if(error.startsWith("会话分叉失败"))return; // session:fork reports the same error in its ack
      clearControl();statusSeen=true;if(pending!=null&&pending.observeError(error)){busy=false;break;}
      finishStream();busy=false;
      if(Delivery.writer(error)){page.hint=Delivery.CONFLICT;break;}
      add(page.rows,INFO,"请求失败 · "+error);changed(false);break;}
    case "approval_request":case "user_input_request":awaiting=busy=true;syncNeeds();break;
    case "approval_revoked":showNeed(null);syncNeeds();break;
    default:return;
   }update(null);
 }
 void bind(String id){if(!thread.isEmpty()||id.isEmpty())return;thread=id;cache.put(scope(),page);remember();presence(foreground);}
 void remember(){if(thread.isEmpty())return;all.put(thread,new Chat(thread,cwd,name,System.currentTimeMillis()));saveIndex();prefs.edit().putString("thread",thread).putString("cwd",cwd).putString("title",cut(name,90)).apply();}
 void ask(String op,JSONObject p,Consumer<JSONObject> cb){int e=epoch;wire.ask(op,p,a->ui.post(()->{if(e==epoch&&alive)cb.accept(a);}));}
 // Directory snapshots contain only names and ids. They use the same device-bound encrypted store as history.
 final Set<String> syncing=new HashSet<>(),stale=new HashSet<>();
 String indexKey(){return Store.scope(origin,device,"","directory-v1");}
 void loadIndex(){
   String key=indexKey();int gen=cacheEpoch,round=dirVersion;
   disk.execute(()->{
     ArrayList<String> paths=new ArrayList<>();LinkedHashMap<String,Chat> chats=new LinkedHashMap<>();
     try{String raw=store.get(key);if(raw==null)return;Controls.restoreIndex(raw,paths,chats);}catch(Exception ignored){return;}
     ui.post(()->{
       if(!alive||gen!=cacheEpoch||round!=dirVersion||online||!key.equals(indexKey()))return;
       for(String dir:paths)if(!dirs.contains(dir))dirs.add(dir);
       all.putAll(chats);drawFolders();
     });
   });
 }
 void saveIndex(){
   if(!online||dirs.isEmpty())return;
   String key=indexKey();ArrayList<String> paths=new ArrayList<>(dirs);ArrayList<Chat> chats=new ArrayList<>(all.values());
   disk.execute(()->{try{store.put(key,Controls.index(paths,chats));}catch(Exception ignored){}});
 }
 void refreshList(){
   if(!online){if(connecting)toast("正在连接电脑…");else {retry=0;login();}return;}
   browse();syncNeeds();
 }
 void browse(){
   if(!online||dirs.isEmpty()||archiving)return;
   lastList=clock();int round=++dirVersion;syncing.clear();syncing.addAll(dirs);stale.clear();
   all.values().removeIf(c->!dirs.contains(c.cwd));cursors.keySet().retainAll(dirs);drawFolders();
   for(String dir:dirs)ask("thread:list",obj("cwd",dir,"limit",60),a->{
     if(round!=dirVersion)return;syncing.remove(dir);
     if(Controls.replace(all,dir,a)){
       JSONArray rows=a.optJSONArray("threads");for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);trackActivity(str(row,"id"),row);}
       cursors.remove(dir);String c=str(a,"nextCursor");if(!c.isEmpty())cursors.put(dir,c);
       Chat refreshed=all.get(thread);if(refreshed!=null&&dir.equals(cwd)&&!refreshed.name.equals(name)){
         name=refreshed.name;prefs.edit().putString("title",cut(name,90)).apply();title.setText(name);
       }
       saveIndex();
     }else stale.add(dir);
     drawFolders();
     if(syncing.isEmpty()&&thread.isEmpty()&&!ready&&instance.isEmpty()&&version==0){
       Chat newest=null;for(Chat c:all.values())if(!stale.contains(c.cwd)&&(newest==null||newest.time<c.time))newest=c;
       choose(newest==null?new Chat("",cwd,"新对话",0):newest,true);
     }
   });
 }
 void more(String dir){
   if(!online||syncing.contains(dir)||stale.contains(dir)){toast("请先刷新工作区");return;}
   String c=cursors.get(dir);if(c==null)return;int round=dirVersion;syncing.add(dir);drawFolders();
   ask("thread:list",obj("cwd",dir,"cursor",c,"limit",60),a->{
     if(round!=dirVersion)return;syncing.remove(dir);
     if(a.optBoolean("ok")&&a.optJSONArray("threads")!=null){
       merge(all,dir,a.optJSONArray("threads"));cursors.remove(dir);String next=str(a,"nextCursor");if(!next.isEmpty())cursors.put(dir,next);saveIndex();
     }else toast("加载失败，请重试");drawFolders();
   });
 }

 TextView settingsStatus;TextView attention;AlertDialog review;JSONObject need;String turn="";int needsTicket;
 boolean statusSeen,awaiting,deciding,stopping,uncertainStop;
 final Set<String> waitingIds=new HashSet<>(),activeIds=new HashSet<>();
 void trackActivity(String id,JSONObject data){
   if(id.isEmpty())return;String type=str(data.optJSONObject("status"),"type");
   if("active".equals(type))activeIds.add(id);
   else if("idle".equals(type)||"notLoaded".equals(type)||"systemError".equals(type))activeIds.remove(id);
 }
 void showNeed(JSONObject next){
   if(review!=null&&(next==null||!str(next,"needId").equals(str(need,"needId"))||!str(next,"state").equals(str(need,"state")))){review.dismiss();review=null;}
   need=next;
 }
 void clearControl(){needsTicket++;turn="";showNeed(null);statusSeen=awaiting=deciding=stopping=uncertainStop=false;}
 void syncNeeds(){
   if(!online||!ready||instance.isEmpty())return;
   int ticket=++needsTicket,v=version;
   ask("needs-you:snapshot",obj(),a->{
     if(v!=version||ticket!=needsTicket||!ready)return;
     JSONArray rows=a.optJSONArray("needs");if(!a.optBoolean("ok")||rows==null)return;
     JSONObject next=null;waitingIds.clear();
     for(int i=0;i<rows.length();i++){
       JSONObject n=rows.optJSONObject(i);if(n==null)continue;
       waitingIds.add(str(n.optJSONObject("target"),"threadId"));
       if(next==null&&Controls.targets(n,instance,thread,turn))next=n;
     }
     showNeed(next);if(next!=null){busy=true;awaiting=true;if(turn.isEmpty())turn=str(next.optJSONObject("target"),"turnId");}
     drawFolders();update(null);
   });
 }
 void readStatus(JSONObject p){
   if(!str(p,"sessionId").isEmpty()&&!thread.isEmpty()&&!thread.equals(str(p,"sessionId")))return;
   if(thread.isEmpty())bind(str(p,"sessionId"));
   String next=str(p,"turnId");boolean changed=!turn.equals(next);
   if(changed){needsTicket++;showNeed(null);deciding=stopping=false;}
   String reason=str(p,"reason");
   if("interrupt".equals(reason)||"interrupt_cleared_queue".equals(reason)||"turn_interrupted".equals(reason)||"turn_completed".equals(reason)||"turn_failed".equals(reason))activeIds.remove(thread);
   statusSeen=true;turn=next;awaiting=p.optInt("pendingApprovals")>0||"awaiting_approval".equals(str(p,"state"));
   busy=p.optBoolean("busy")||awaiting||p.optInt("queueLength")>0;
   if(!busy){finishStream();showNeed(null);turn="";stopping=false;waitingIds.remove(thread);}
   if(awaiting||changed||need!=null||"thread_select".equals(str(p,"reason")))syncNeeds();
 }
 void refreshStatus(){
   if(!online){login();return;}
   if(sending||deciding||stopping||archiving||!moving.isEmpty()){toast("正在等待电脑确认");return;}
   if(busy&&ready&&!thread.isEmpty()){
     int v=version;syncNeeds();
     ask("thread:select",obj("threadId",thread,"cwd",cwd),a->{
       if(v==version&&(!Controls.ack(a,thread)||!instance.equals(str(a,"instanceId"))))choose(new Chat(thread,cwd,name,0),true);
     });return;
   }
   choose(new Chat(thread,cwd,name,0),true);
 }
 void reviewNeed(){
   if(need==null){refreshStatus();return;}
   if(deciding||stopping||archiving||review!=null)return;
   JSONObject n=need;int v=version;
   AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("请核对电脑操作")
     .setMessage(name+" · "+Controls.suffix(thread)+"\n"+cwd+Controls.details(n))
     .setNeutralButton("稍后",null);
   String decline=Controls.offers(n,"decline")?"decline":Controls.offers(n,"cancel")?"cancel":"";
   if(!decline.isEmpty())b.setNegativeButton(decline.equals("cancel")?"取消操作":"拒绝",(d,k)->{if(v==version)resolve(n,decline,false);});
   if(Controls.canAllow(n))b.setPositiveButton("item/permissions/requestApproval".equals(str(n.optJSONObject("payload"),"kind"))?"仅本轮授权":"仅允许这次",(d,k)->{if(v==version)resolve(n,"accept",false);});
   review=b.create();review.setOnDismissListener(d->{if(review==d)review=null;});review.show();
 }
 boolean sameNeed(JSONObject n){return need!=null&&str(n,"needId").equals(str(need,"needId"))&&Controls.targets(need,instance,thread,turn);}
 void resolve(JSONObject n,String decision,boolean stopAfter){
   if(!online||!ready||!sameNeed(n)||deciding||stopping||archiving){toast("状态已变化，请重新查看");return;}
   JSONObject data=Controls.decision(need,instance,thread,turn,decision);
   if(data==null){toast("请求已变化，请刷新");syncNeeds();return;}
   String id=str(n,"needId"),targetTurn=str(data,"turnId");int v=version;deciding=true;update(null);
   ask("user:approval",data,a->{
     if(v!=version)return;deciding=false;
     boolean ok=Controls.ack(a,thread)&&id.equals(str(a,"needId"))&&instance.equals(str(a,"instanceId"));
     if(ok&&sameNeed(n))showNeed(null);
     if(!ok)toast("处理结果未确认，正在重新核对，请勿重复授权");
     else if(stopAfter&&busy&&targetTurn.equals(turn))interrupt(targetTurn);
     else toast("accept".equals(decision)?"已同意本次请求":"已拒绝操作");
     update(null);syncNeeds();
   });
 }
 void stopReply(){
   if(deciding||stopping||archiving)return;
   final String t=turn;int v=version;JSONObject n=need;
   if(t.isEmpty()||awaiting&&n==null){toast("正在重新核对当前回复，请稍后再点停止");refreshStatus();return;}
   String deny=Controls.offers(n,"cancel")?"cancel":Controls.offers(n,"decline")?"decline":"";
   new AlertDialog.Builder(this).setTitle("停止当前回复？").setMessage(name+" · "+Controls.suffix(thread)+"\n"+cwd+"\n\n"+(deny.isEmpty()?"":"将先拒绝当前操作。")+"停止也会清空这个会话的排队消息，不会删除历史。")
     .setNegativeButton("继续等待",null).setPositiveButton(deny.isEmpty()?"停止":"拒绝并停止",(d,k)->{
       if(!online||!ready||v!=version||!busy||!t.equals(turn)||sending||deciding||stopping||archiving||(n==null?need!=null:!sameNeed(n))){toast("回复状态已变，请重新查看");return;}
       if(!deny.isEmpty())resolve(n,deny,true);else interrupt(t);
     }).show();
 }
 void interrupt(String t){
   JSONObject data=Controls.interrupt(instance,thread,t);if(data==null||!t.equals(turn)||!busy)return;
   int v=version;stopping=true;uncertainStop=false;update(null);
   ask("user:interrupt",data,a->{
     if(v!=version||(!turn.isEmpty()&&!t.equals(turn)))return;
     stopping=false;
     if(!Controls.ack(a,thread)||!instance.equals(str(a,"instanceId"))||uncertainStop)toast("停止结果未确认，请核对会话状态");
     else if(!busy)toast("本轮已停止");
     if(busy)refreshStatus();update(null);
   });
 }

 boolean archiving,renaming;Chat confirmAfterOpen;
 String identify(Chat c){return cut(c.name,120)+"\n"+c.cwd+"\n编号末尾："+Controls.suffix(c.id)+(c.time>0?"\n最近使用："+new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.CHINA).format(new Date(c.time)):"");}
 void manage(Chat c){
   if(!online||archiving||sending||renaming||deciding||stopping||!dirs.contains(c.cwd)){toast("请先连接并等待同步完成");return;}
   int e=epoch;
   new AlertDialog.Builder(this).setTitle(identify(c)).setItems(new String[]{"重命名","删除会话（移至归档）"},(d,k)->{
     if(!online||e!=epoch||!all.containsKey(c.id)||archiving||renaming||sending||stopping||deciding)return;
     if(k==0){
       EditText field=new EditText(this);field.setSingleLine(true);field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});field.setText(c.name);field.selectAll();
       new AlertDialog.Builder(this).setTitle("重命名 · "+Controls.suffix(c.id)).setView(field).setMessage("也会更新电脑上的会话名称。")
         .setNegativeButton("取消",null).setPositiveButton("保存",(x,y)->{if(e==epoch&&all.containsKey(c.id))rename(c,field.getText().toString().trim());}).show();
     }else if(c.id.equals(thread)&&c.cwd.equals(cwd))confirmArchive(c);
     else{choose(c,false);if(thread.equals(c.id))confirmAfterOpen=c;}
   }).show();
 }
 void rename(Chat c,String value){
   if(!online||!moving.isEmpty()||renaming||archiving||value.isEmpty()){toast("暂时无法重命名");return;}
   renaming=true;
   ask("thread:rename",obj("cwd",c.cwd,"threadId",c.id,"name",value),a->{
     renaming=false;
     if(Controls.ack(a,c.id)&&value.equals(str(a,"name"))){
       if(all.containsKey(c.id))all.put(c.id,new Chat(c.id,c.cwd,value,c.time));
       if(c.id.equals(thread)){name=value;title.setText(value);prefs.edit().putString("title",value).apply();}
       saveIndex();drawFolders();
     }else toast("名称未确认，请刷新列表核对");
     browse();
   });
 }
 boolean archiveReady(Chat c){return !tracking()&&moving.isEmpty()&&online&&ready&&statusSeen&&!activeIds.contains(c.id)&&!syncing.contains(c.cwd)&&!stale.contains(c.cwd)&&!busy&&!awaiting&&!sending&&!deciding&&!stopping&&!archiving&&!renaming&&need==null&&turn.isEmpty()&&thread.equals(c.id)&&cwd.equals(c.cwd)&&all.containsKey(c.id)&&!instance.isEmpty();}
 void confirmArchive(Chat c){
   if(!archiveReady(c)){toast(busy||awaiting?"请先点 ■ 停止回复或处理待确认操作":activeIds.contains(c.id)?"电脑仍显示运行中，请刷新后核对":"请等会话状态同步后再试");return;}
   int v=version;
   new AlertDialog.Builder(this).setTitle("移至归档？").setMessage(identify(c)+"\n\n电脑和手机的普通列表都会隐藏这条会话。可在工作区底部的「已归档」恢复，不会删除工作区文件。未发送的草稿不会保存。")
     .setNegativeButton("取消",null).setPositiveButton("移至归档",(d,k)->{
       if(v!=version||!archiveReady(c)){toast("会话状态已变化，请重新核对");return;}
       // Recheck runtime plus approvals after the user has confirmed, never archive from a cached row alone.
       archiving=true;update(null);
       ask("needs-you:snapshot",obj(),a->{
         archiving=false;
         if(v!=version||!archiveReady(c)||!a.optBoolean("ok")||Controls.blocksArchive(a.optJSONArray("needs"),c.id)){
           update(null);toast("未能确认会话空闲，未归档");syncNeeds();return;
         }
         archiving=true;update(null);
         ask("thread:archive",obj("threadId",c.id,"cwd",c.cwd),result->{
           archiving=false;update(null);
           if(!Controls.ack(result,c.id)){toast("归档结果未确认，请刷新列表核对");return;}
           all.remove(c.id);waitingIds.remove(c.id);saveIndex();
           if(c.id.equals(thread)&&v==version){
             prefs.edit().remove("thread").remove("title").apply();choose(new Chat("",c.cwd,"新对话",0),false);
           }
           cache.remove(Store.scope(origin,device,c.cwd,c.id));toast("已移至归档，可在工作区底部恢复");browse();
         });
       });
     }).show();
 }
 void archives(){
   if(!online||dirs.isEmpty()||archiving){toast("请先连接电脑");return;}
   int e=epoch;String[] paths=dirs.toArray(new String[0]);String[] names=new String[paths.length];
   for(int i=0;i<paths.length;i++)names[i]=label(paths[i]);
   new AlertDialog.Builder(this).setTitle("查看哪个工作区的归档？").setItems(names,(d,k)->{if(e==epoch)archivePage(paths[k],"");}).show();
 }
 void archivePage(String dir,String cursor){
   int e=epoch;toast("正在读取归档…");
   ask("thread:list",obj("cwd",dir,"archived",true,"limit",60,"cursor",cursor.isEmpty()?null:cursor),a->{
     if(!a.optBoolean("ok")||a.optJSONArray("threads")==null){toast("归档未同步，请重试");return;}
     LinkedHashMap<String,Chat> archived=new LinkedHashMap<>();merge(archived,dir,a.optJSONArray("threads"));
     ArrayList<Chat> rows=new ArrayList<>(archived.values());ArrayList<String> names=new ArrayList<>();
     for(Chat c:rows)names.add(cut(c.name,48)+" · "+Controls.suffix(c.id));String next=str(a,"nextCursor");if(!next.isEmpty())names.add("下一页 ›");
     if(names.isEmpty()){toast("这个工作区没有归档会话");return;}
     new AlertDialog.Builder(this).setTitle(label(dir)+" · 已归档").setItems(names.toArray(new String[0]),(d,k)->{
       if(e!=epoch||!online)return;if(k==rows.size()){archivePage(dir,next);return;}
       Chat c=rows.get(k);new AlertDialog.Builder(this).setTitle("恢复会话？").setMessage(identify(c)).setNegativeButton("取消",null).setPositiveButton("恢复",(x,y)->{
         if(e!=epoch||!online||archiving||!dirs.contains(dir))return;
         ask("thread:unarchive",obj("cwd",dir,"threadId",c.id),ans->{
           if(!Controls.ack(ans,c.id)){toast("恢复结果未确认，请刷新核对");return;}
           all.put(c.id,c);collapsed.remove(dir);saveIndex();toast("已恢复会话");browse();
         });
       }).show();
     }).setNegativeButton("关闭",null).show();
   });
 }

 void choose(Chat c,boolean force){
   if(archiving||deciding||stopping){toast("请等电脑确认");return;}
   if(!dirs.contains(c.cwd)){toast("工作区已变化，请刷新");return;}
   if(sending){toast(forking?"正在创建分支":"请等消息发送确认");return;}if(!online){toast("请先重新连接");return;}
   if(!thread.equals(c.id)||!cwd.equals(c.cwd))presence(false);
   cancelHandoff();
   if(!force)hidePanel();
   clearControl();confirmAfterOpen=null;stash();boolean same=thread.equals(c.id)&&cwd.equals(c.cwd)&&force;if(!same&&!thread.isEmpty()&&busy)page.fetched=0;
   cancelOlder();streaming=null;pictures.reset(false);failedPhotos.evictAll();manualPhotos=false;refreshVersion=-1;int v=++version;thread=c.id;cwd=c.cwd;name=c.name;instance="";ready=busy=loading=failed=false;photoVersion++;photo=null;photoUrl=null;attachment.setVisibility(View.GONE);
   if(!same)page=thread.isEmpty()?new Page():cache.get(scope());if(page==null)page=new Page();if(!thread.isEmpty()&&all.containsKey(thread))name=all.get(thread).name;
   if(!thread.isEmpty()){cache.put(scope(),page);trim();prefs.edit().putString("thread",thread).putString("cwd",cwd).putString("title",cut(name,90)).apply();}
   page.tracking=thread.isEmpty()?"":prefs.getString(queueKey(),"");
   input.setText(page.draft);input.setSelection(input.length());
   photo=page.draftImage;if(photo!=null){photoUrl="data:image/jpeg;base64,"+str(photo,"data");attachment.setText("已选 1 张图片   ×");attachment.setVisibility(View.VISIBLE);}
   loading=!thread.isEmpty()&&(compact||force||!page.loaded||page.fetched==0||SystemClock.elapsedRealtime()-page.fetched>20000);
   if(!same||openedAt==0)measureOpen(page.loaded);
   if(same&&feed!=null&&page.loaded){feed.notifyDataSetChanged();measureFrame();}
   if(!same||feed==null)showPage();
   update("正在同步…");restore(page);
   ask(thread.isEmpty()?"session:new":"thread:select",obj("threadId",thread,"cwd",cwd),a->{
     if(v!=version)return;instance=str(a,"instanceId");if(!a.optBoolean("ok")||instance.isEmpty()||!cwd.equals(str(a,"cwd"))||!thread.equals(str(a,"threadId"))){instance="";loading=false;failed=true;pictures.reset(false);update("打开失败 · 点此重试");if(feed!=null&&page.loaded)feed.notifyDataSetChanged();return;}
     ready=true;pumpPhotos();presence(foreground);watchQueue();if(thread.isEmpty())statusSeen=true;syncNeeds();if(page.newBranch&&loading)startRefresh(v);update(null);if(feed!=null&&page.loaded)feed.notifyDataSetChanged();
   });
   if(loading&&!page.newBranch){
     // Selection and the local read overlap. Give the encrypted revision a head start, but never block on slow storage.
     if(compact&&page.restoring)ui.postDelayed(()->startRefresh(v),120);else startRefresh(v);
   }
 }
 void startRefresh(int v){
   if(!alive||!online||v!=version||!loading||refreshVersion==v)return;
   refreshVersion=v;historyRequest(v,compact);
 }
 void historyRequest(int v,boolean fast){
   cancelOlder();
   int edits=page.edits,e=epoch,known=page.before+page.rows.size();String id=thread,revision=(!paged&&page.before>0)?"":page.revision;
   boolean windows=fast&&paged;long began=clock();syncStat="请求中…";
   JSONObject query=obj("threadId",id,"cwd",cwd,"revision",fast?revision:null);
   if(windows)query=obj("threadId",id,"cwd",cwd,"revision",revision,"known",known,"paged",true,"checkId",tracking()?page.tracking:null);
   wire.ask(fast?"pocket:history":"thread:history",query,fast?12000:25000,a->{
     long received=clock();
     JSONObject t=a.optJSONObject("thread");String sid=fast?str(a,"threadId"):str(t,"id");
     boolean same=fast&&a.optBoolean("unchanged")&&!revision.isEmpty()&&revision.equals(str(a,"revision"));
     boolean ok=a.optBoolean("ok")&&(id.equals(sid)||!fast&&sid.isEmpty())&&(!fast||same||a.optJSONArray("rows")!=null);
     ArrayList<Row> rows=ok&&!same?history(a):null;
     boolean delta=windows&&a.has("appendAt");
     boolean valid=ok&&(!windows||same||(delta?validDelta(a,known,rows.size()):validWindow(a,a.optInt("total"),a.optInt("total"),rows.size())));
     ui.post(()->{if(!alive||epoch!=e||v!=version||shell==null)return;
       syncStat=(same?"无变化":delta?"增量":windows?"最近记录":"兼容模式")+" · "+(received-began)+" ms"+
         (a.has("serverMs")?"\n电脑处理："+a.optInt("serverMs")+" ms · 正文包 "+a.optInt("rowBytes")+" B":"")+"\n回调至界面："+(clock()-received)+" ms";
       if(edits!=page.edits||sending){loading=false;update(null);return;}
       // A transport timeout must not trigger a larger download on the same connection.
       if(!ok&&fast&&!failed&&"history unavailable".equals(str(a,"error"))&&((page.newBranch&&!page.loaded&&ready)||(windows?a.optBoolean("standardRequired"):!page.loaded))){historyRequest(v,false);return;}
       loading=false;
       if(!valid || page.newBranch&&!page.loaded&&!same&&rows.isEmpty()){syncStat+=" · 失败";failed=true;update(str(a,"error").contains("超时")?"同步超时 · 点此重试":"历史未同步 · 点此重试");return;}
       if(!same&&page.loaded&&rows.isEmpty()&&!page.rows.isEmpty()){failed=true;update("仅本地记录 · 点此重试");return;}
       // Preserve a larger cached window when disk restoration won the race.
       boolean alreadyLoaded=windows&&page.loaded&&!page.revision.isEmpty()&&page.revision.equals(str(a,"revision"))&&page.before+page.rows.size()==a.optInt("total");
       if(!same&&!alreadyLoaded){
         if(page.loaded)stash();
         if(delta){page.rows.addAll(rows);}
         else{page.rows=rows;page.before=windows?cursor(a):0;page.pos=page.savedFirst=-1;page.limit=24;}
         page.loaded=true;page.revision=fast?str(a,"revision"):"";trim();
         if(delta){feed.notifyDataSetChanged();if(page.pos<0)bottom();}else showPage();persist();
       }
       if(windows&&tracking()){
         String state=Controls.queueProgress(a,id,page.tracking);
         if("seen".equals(state))page.queueNote="电脑已收到 · 正在处理";
         if("ended".equals(state)||"aborted".equals(state)){
           boolean uncertain=Delivery.UNCERTAIN.equals(page.hint);clearTracking();
           page.hint=uncertain?Delivery.UNCERTAIN:"ended".equals(state)?"":"电脑端本轮已中断 · 请核对记录";
         }
       }
       page.fetched=clock();update(null);scheduleOlder(v);
     });
   });
 }
 // Keep a prefetched page hidden above the adapter window until the user scrolls.
 // Offset the adapter by exactly the inserted row count, so existing views do not move.
 void cancelOlder(){olderTicket++;olderPending=revealPending=tapPending=false;}
 void scheduleOlder(int v){
   if(page.before<=0||!paged||feed==null||feed.first>8)return;
   ui.postDelayed(()->{if(v==version&&foreground&&feed!=null&&feed.first<=8)older(false);},850);
 }
 void older(boolean reveal){
   if(!alive||feed==null||page.before<=0||thread.isEmpty())return;
   if(olderPending){revealPending|=reveal;tapPending|=reveal;return;}
   if(!online||!paged||!ready||busy||sending||loading||!moving.isEmpty()){if(reveal)toast(online?"请等待同步完成":"联网后可读取更早消息");return;}
   if(page.revision.isEmpty()){if(reveal){loading=true;failed=false;update(null);historyRequest(version,true);}return;}
   int v=version,ticket=++olderTicket,edits=page.edits,end=page.before,total=end+page.rows.size();
   long began=clock();String id=thread,rev=page.revision;
   olderPending=true;revealPending=tapPending=reveal;olderStat="预取中…";
   if(reveal)toast("正在读取更早消息…");
   wire.ask("pocket:history",obj("cwd",cwd,"threadId",id,"revision",rev,"before",end,"paged",true),15000,a->{
     boolean ok=a.optBoolean("ok")&&id.equals(str(a,"threadId"))&&rev.equals(str(a,"revision"))&&a.has("rows");
     ArrayList<Row> batch=ok?history(a):null;
     ui.post(()->{
       if(!alive||v!=version||ticket!=olderTicket||feed==null)return;
       boolean open=revealPending,tapped=tapPending;cancelOlder();
       if(sending||page.edits!=edits||!rev.equals(page.revision)||page.before!=end)return;
       olderStat=(clock()-began)+" ms";
       if(!ok||!validWindow(a,end,total,batch.size())){
         olderStat+=" · 未合并";
         if(open&&a.optBoolean("stale")&&!busy&&!sending){loading=true;failed=false;update(null);historyRequest(v,true);}
         else if(open)toast("更早记录未加载，请重试");return;
       }
       page.before=cursor(a);page.rows.addAll(0,batch);feed.first+=batch.size();trim();persist();
       if(open&&!scrolling&&(tapped||list.getFirstVisiblePosition()<=3))expandOlder(tapped);
     });
   });
 }
 void expandOlder(boolean tap){
   if(feed==null)return;
   if(feed.first==0){older(tap);return;}
   int old=feed.first,visible=list.getFirstVisiblePosition();
   int offset=list.getChildCount()==0?0:list.getChildAt(0).getTop()-list.getPaddingTop();
   page.limit=Math.max(page.limit+24,page.rows.size()-old+1);
   feed.first=start(page.rows,page.limit);feed.notifyDataSetChanged();
   int shift=old-feed.first+(feed.header()?0:-1);
   int index=tap?Math.max(0,shift-2):Math.max(0,visible+shift);
   list.setSelectionFromTop(index,tap?0:offset);scheduleOlder(version);
 }
 void nearTop(){
   if(feed==null||!feed.header()||list==null||list.getFirstVisiblePosition()>3)return;
   if(feed.first>0){if(!scrolling)expandOlder(false);}
   else if(online&&ready&&paged&&!loading&&!busy&&!sending&&!page.revision.isEmpty()){
     older(false);if(olderPending)revealPending=true;
   }
 }
 void trim(){long size=0;for(Page p:cache.values())for(Row r:p.rows)size+=r.text.length();Iterator<Page> it=cache.values().iterator();while((size>8000000||cache.size()>7)&&it.hasNext()){Page p=it.next();if(p==page)continue;for(Row r:p.rows)size-=r.text.length();it.remove();}}
 void settle(String id){
   Delivery d=pending;if(d==null||d.active())return;
   pending=null;sending=false;
   if(d.commit(page.rows,photoUrl)){
     if(thread.isEmpty()||name.equals("新对话"))name=cut(d.text.isEmpty()?"图片对话":d.text,45);
     bind(id);remember();page.hint="";input.setText("");page.draft="";page.draftImage=null;
     photoVersion++;photo=null;photoUrl=null;attachment.setVisibility(View.GONE);changed(true);
     if(!busy&&page.loaded)persist(); // result can precede the send acknowledgement
   }else{
     page.hint=d.failure();stash();
     if(Delivery.writer(d.detail))busy=false;
   }
   update(null);
 }
 void presence(boolean shown){
   if(!handoffEnabled||!online||!ready||instance.isEmpty()||thread.isEmpty())return;
   ask("pocket:presence",obj("instanceId",instance,"threadId",thread,"cwd",cwd,"foreground",shown),a->{});
 }
 void cancelHandoff(){handoffTicket++;moving="";}
 boolean canHandoff(){
   return !tracking()&&online&&ready&&foreground&&statusSeen&&!thread.isEmpty()&&!instance.isEmpty()&&!busy&&!awaiting&&!sending&&!deciding&&!stopping&&!uncertainStop&&!archiving&&!renaming&&need==null&&turn.isEmpty();
 }
 static final String QUEUE_OFF="未发送 · 电脑排队未授权或已过期，点此查看";
 static final String QUEUE_TEXT="未发送 · 电脑排队仅支持 1–4000 字纯文字，点此查看";
 boolean hasConflict(){return Delivery.CONFLICT.equals(page.hint)||QUEUE_OFF.equals(page.hint)||QUEUE_TEXT.equals(page.hint);}
 void checkUncertain(){
   int v=version;Page current=page;
   new AlertDialog.Builder(this).setTitle("上一条消息还没确认")
     .setMessage("请先核对手机或电脑上的对话。如果已经收到，不要重复发送。")
     .setPositiveButton("刷新记录",(d,k)->{if(v==version)refreshStatus();})
     .setNeutralButton("我已核对",(d,k)->{
       if(v==version&&page==current&&!tracking()&&Delivery.UNCERTAIN.equals(page.hint)){page.hint="";update(null);}
     }).setNegativeButton("取消",null).show();
 }
 void explainConflict(){
   if(tracking()){reviewQueue();return;}
   if("acquire".equals(moving)){cancelHandoff();page.hint="已取消检查，草稿未发送";update(null);return;}
   if(Delivery.UNCERTAIN.equals(page.hint)){checkUncertain();return;}
   if(!moving.isEmpty()||sending){toast("请等待电脑确认");return;}
   int v=version;String target=instance;
   boolean conflict=hasConflict();
   AlertDialog.Builder box=new AlertDialog.Builder(this).setTitle(conflict?"原会话已被占用":"会话选项")
     .setMessage(QUEUE_TEXT.equals(page.hint)?"请移除图片并保留 1–4000 字纯文字，再点 ↑ 发送。也可以在新分支发送图片。":
       conflict?"请在电脑运行「node suixing.mjs queue "+Controls.suffix(device)+" 2h」授权本机，再点 ↑ 发送。也可以创建独立分支。":"直接点 ↑ 发送即可。离开会话或退到后台后，随行会尝试自动归还空闲会话。")
     .setNegativeButton("关闭",null);
   if(handoffEnabled)box.setPositiveButton("归还电脑",(d,k)->{if(v==version&&target.equals(instance))releaseThread();});
   if(conflict)box.setNeutralButton("创建分支",(d,k)->{if(v==version&&target.equals(instance))offerFork();});
   box.show();
 }
 void releaseThread(){
   if(!canHandoff()||!moving.isEmpty()){toast("请等会话空闲后再归还");return;}
   String id=thread,target=instance,dir=cwd;int v=version,ticket=++handoffTicket;
   moving="release";update(null);
   ask("pocket:handoff",obj("threadId",id,"instanceId",target,"cwd",dir,"action","release"),a->{
     if(ticket!=handoffTicket||v!=version)return;
     cancelHandoff();update(null);
     String state=Controls.handoff(a,id,target,dir,"release");
     toast("released".equals(state)?"已归还电脑":"notHeld".equals(state)?"随行未占用原会话":"未确认归还，请先核对会话状态");
   });
 }
 // Only a random receipt ID persists. Draft text never goes to preferences or a retry queue.
 int watchGeneration;
 String queueKey(){return "desktop-queue:"+UUID.nameUUIDFromBytes(scope().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 boolean tracking(){return !page.tracking.isEmpty();}
 void clearTracking(){watchGeneration++;prefs.edit().remove(queueKey()).apply();page.tracking=page.queueNote="";}
 void watchQueue(){
   int gen=++watchGeneration;
   if(!tracking()||!online||!foreground||!ready||!paged||sending)return;
   int v=version;long started=clock();
   ui.postDelayed(new Runnable(){public void run(){
     if(!alive||!foreground||!online||!ready||v!=version||gen!=watchGeneration||!tracking())return;
     long elapsed=clock()-started;
     if(elapsed>150000){page.queueNote="已暂停刷新，请在电脑核对，勿重发";update(null);return;}
     if(!loading&&!busy&&!sending&&!scrolling&&!olderPending&&!deciding&&!archiving&&!stopping){
       loading=true;failed=false;update(null);historyRequest(v,true);
     }
     ui.postDelayed(this,elapsed<20000?3000:8000);
   }},1000);
 }
 void reviewQueue(){
   if(sending){toast("请等排队确认");return;}
   int v=version;String req=page.tracking;
   new AlertDialog.Builder(this).setTitle("核对电脑端记录").setMessage("排队不代表执行完成。请在电脑查看原会话、审批或停止。关闭手机、停止跟踪、关闭排队开关都不会撤销已排的消息。\n\n仅在电脑已核对结果后停止跟踪，否则可能重复发送。")
     .setPositiveButton("刷新记录",(d,k)->{if(v==version&&req.equals(page.tracking)&&!loading)refreshStatus();})
     .setNegativeButton("返回",null).setNeutralButton("已核对，停止跟踪",(d,k)->{
       if(v!=version||!req.equals(page.tracking)||sending)return;
       clearTracking();page.hint="已停止跟踪，未撤销排队消息";update(null);
     }).show();
 }
 boolean autoQueue(){return prefs.getBoolean("autoQueue",true);}
 boolean routeReady(Controls.SendPlan plan){
   return alive&&panel==null&&handoffEnabled&&canHandoff()&&paged&&!loading&&!failed&&page.loaded&&
     !Delivery.UNCERTAIN.equals(page.hint)&&plan.matches(thread,instance,cwd,input.getText().toString().trim(),photoVersion,page.edits);
 }
 void routeSend(String msg){
   Controls.SendPlan plan=new Controls.SendPlan(thread,instance,cwd,msg,photoVersion,page.edits);
   if(!routeReady(plan)){toast(failed?"请先点顶部重试同步":"请等会话同步完成再发送");return;}
   int ticket=++handoffTicket,v=version;
   moving="acquire";cancelOlder();stash();update(null);
   ask("pocket:handoff",plan.probe(),a->{
     if(ticket!=handoffTicket||v!=version)return;
     if(!routeReady(plan)){abortProbe("状态或草稿已变化，未发送");return;}
     String route=plan.route(a,photo!=null||attachment.getVisibility()==View.VISIBLE);
     if("acquired".equals(route)){
       // A released thread can have newer desktop turns. Never submit against a stale snapshot.
       String rev=page.revision;
       if(!reference(rev)){
         // Live mobile turns have no projected revision until the next history read.
         if(page.edits==0){abortProbe("请先刷新原会话，未发送");refreshStatus();return;}
         cancelHandoff();sendDirect(msg);return;
       }
       ask("pocket:history",obj("threadId",plan.id,"cwd",plan.dir,"paged",true,"revision",rev),h->{
         if(ticket!=handoffTicket||v!=version)return;
         if(!routeReady(plan)||!rev.equals(page.revision)){abortProbe("状态或草稿已变化，未发送");return;}
         if(!Controls.ack(h,plan.id)||!h.optBoolean("unchanged")||!rev.equals(str(h,"revision"))){
           abortProbe("请核对最新记录后再发送");refreshStatus();return;
         }
         cancelHandoff();sendDirect(msg);
       });return;
     }
     cancelHandoff();
     if("queue".equals(route)){
       if(autoQueue()){sendQueue(plan);return;}
       update(null);int check=handoffTicket;
       new AlertDialog.Builder(this).setTitle("排到电脑原会话？")
         .setMessage(identify(new Chat(thread,cwd,name,0))+"\n\n沿用电脑权限，可能延后执行。审批和停止请在电脑操作。\n\n"+msg)
         .setNegativeButton("取消",null).setPositiveButton("排队发送",(d,k)->{
           if(check==handoffTicket&&v==version)sendQueue(plan);else toast("状态已变化，未发送");
         }).show();return;
     }
     switch(route){
       case "disabled":page.hint=QUEUE_OFF;toast("请在电脑运行「node suixing.mjs queue "+Controls.suffix(device)+" 2h」授权本机");break;
       case "unsupported":page.hint=QUEUE_TEXT;toast("电脑排队仅支持 1–4000 字纯文字，草稿已保留");break;
       case "busy":page.hint="会话忙，暂未发送 · 请稍后重试";break;
       default:page.hint="未确认会话状态，草稿未发送 · 请点顶部刷新";
     }
     update(null);
   });
 }
 void abortProbe(String reason){cancelHandoff();page.hint=reason;update(null);}
 void sendQueue(Controls.SendPlan plan){
   if(!routeReady(plan)||!moving.isEmpty()||photo!=null||attachment.getVisibility()==View.VISIBLE){toast("草稿或状态已变化，未发送");return;}
   String req=UUID.randomUUID().toString();int v=version;
   JSONObject payload=plan.takeQueue(req);if(payload==null)return;
   if(!prefs.edit().putString(queueKey(),req).commit()){toast("无法保存回执编号，未发送");return;}
   cancelHandoff();cancelOlder();stash();page.tracking=req;page.queueNote="";sending=true;update(null);
   ask("pocket:queue",payload,a->{
     if(v!=version||!plan.target.equals(instance)||!req.equals(page.tracking))return;
     sending=false;String result=Controls.queueAck(a,plan.id,plan.target,plan.dir,req);
     if("queued".equals(result)){
       input.setText("");page.draft="";page.hint="";page.queueNote="已排队 · 等待电脑接收";
     }else if("rejected".equals(result)){
       clearTracking();page.hint="未排队 · 请检查电脑授权、会话状态及已有队列";
     }else page.hint=Delivery.UNCERTAIN;
     update(null);watchQueue();
   });
 }
 void offerFork(){
   if(!hasConflict()||sending||thread.isEmpty())return;
   if(!online||!ready||busy||loading||archiving||renaming){toast("请等待同步或回复结束");return;}
   if(photo==null&&attachment.getVisibility()==View.VISIBLE){toast("图片仍在读取中");return;}
   final int v=version;String source=thread,target=instance,dir=cwd;
   new AlertDialog.Builder(this).setTitle("在新分支继续？")
     .setMessage("从已保存的历史创建独立会话，复制当前草稿，不会替你发送。后续消息不会同步回原会话。两边共用工作区文件，请避免同时修改。若原会话有自动任务，请先确认它已结束。")
     .setNegativeButton("留在原会话",null).setPositiveButton("创建分支",(dialog,which)->{
       if(v!=version||!online||!ready||busy||sending||!target.equals(instance)||!source.equals(thread))return;
       stash();cancelOlder();forking=sending=true;update(null);
       ask("session:fork",obj("instanceId",target,"threadId",source,"ephemeral",false),a->{
         if(v!=version||!forking||!target.equals(instance)||!source.equals(thread))return;
         forking=sending=false;
         if(!Delivery.validFork(a,dir,source,target)){
           update(null);String why=str(a,"error");
           toast(why.startsWith("会话分叉失败")||why.contains("没有可分叉")?"未能创建分支，草稿仍在原会话":"分支结果未确认，请先刷新会话列表");return;
         }
         String id=str(a,"threadId");Page branch=new Page();branch.newBranch=true;branch.draft=page.draft;branch.draftImage=page.draftImage;
         branch.hint="新分支 · 草稿未发送，请确认历史后再发送。";
         cache.put(Store.scope(origin,device,dir,id),branch);
         Chat chat=new Chat(id,dir,Controls.branch(name,id),System.currentTimeMillis());all.put(id,chat);saveIndex();choose(chat,false);rename(chat,chat.name);
       });
     }).show();
 }
 void submit(){
   if(tracking()){reviewQueue();return;}
   if(!moving.isEmpty()){toast("正在核对会话，请稍候");return;}
   if(Delivery.UNCERTAIN.equals(page.hint)&&!busy){checkUncertain();return;}
   if(!online||!ready||instance.isEmpty()||sending){toast("等待连接或发送确认");return;}
   if(!thread.isEmpty()&&!statusSeen&&!busy){toast("正在核对会话状态");refreshStatus();return;}
   if(archiving||deciding||stopping){toast("等待电脑确认");return;}
   if(busy||need!=null){stopReply();return;}
   if(photo==null&&attachment.getVisibility()==View.VISIBLE){toast("图片仍在读取中");return;}if(!page.loaded&&(loading||failed)){toast("请先完成会话同步");return;}
   String msg=input.getText().toString().trim();if(msg.isEmpty()&&photo==null){input.requestFocus();return;}
   if(handoffEnabled&&paged&&!thread.isEmpty()){routeSend(msg);return;}
   sendDirect(msg);
 }
 void sendDirect(String msg){
   String req=UUID.randomUUID().toString(),target=instance;int v=version;
   JSONObject payload=obj("instanceId",target,"threadId",thread.isEmpty()?null:thread,"text",msg,"clientRequestId",req,"attachments",photo==null?null:new JSONArray().put(photo));
   cancelOlder();stash();page.hint="";sentIds.add(req);if(sentIds.size()>64)sentIds.remove(sentIds.iterator().next());
   Delivery d=new Delivery(req,target,msg);pending=d;sending=true;update(null);
   ask("user:message",payload,a->{
     if(v!=version||pending!=d||!instance.equals(target))return;
     d.ack(a,thread);
     if(d.state==Delivery.State.QUEUED){
       update(null);ui.postDelayed(()->{if(alive&&v==version&&pending==d){d.state=Delivery.State.UNKNOWN;settle("");}},90000);
     }else settle(str(a,"threadId"));
   });
 }
 void buildChat(){
   root.removeAllViews();secure(!prefs.getBoolean("screens",true));shell=box(true);root.addView(shell,-1,-1);
   LinearLayout bar=box(false);pad(bar,6,5);TextView menu=iconAction(R.drawable.sidebar,"工作区和会话",this::menu);bar.addView(menu);
   LinearLayout labels=box(true);pad(labels,4,4);title=text("",17,ink,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);labels.addView(title,-1,-2);status=text("",12,dim,false);status.setSingleLine(true);status.setEllipsize(TextUtils.TruncateAt.END);pad(status,0,2);labels.addView(status,-1,-2);
   labels.setOnClickListener(v->refreshStatus());labels.setContentDescription("刷新当前会话");bar.addView(labels,lp(0,-2,1));
   handoffButton=action("•••","会话选项",this::explainConflict);handoffButton.setTextSize(15);handoffButton.setTextColor(dim);bar.addView(handoffButton);TextView plus=iconAction(R.drawable.compose,"新建对话",this::newChat);bar.addView(plus);shell.addView(bar,-1,-2);rule(shell);
   list=new ListView(this);list.setDivider(null);list.setCacheColorHint(0);list.setSelector(new android.graphics.drawable.ColorDrawable(0));list.setClipToPadding(false);pad(list,13,6);list.setItemsCanFocus(true);list.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_DISABLED);FrameLayout viewport=new FrameLayout(this);viewport.addView(list,-1,-1);shell.addView(viewport,lp(-1,0,1));
   jump=action("↓","回到最新消息",this::bottom);jump.setTextSize(22);jump.setTextColor(blue);jump.setBackground(shape(sub,24));jump.setElevation(dp(4));jump.setVisibility(View.GONE);
   FrameLayout.LayoutParams floating=new FrameLayout.LayoutParams(dp(46),dp(46),Gravity.BOTTOM|Gravity.END);
   floating.setMargins(0,0,dp(14),dp(10));viewport.addView(jump,floating);
   list.setOnScrollListener(new AbsListView.OnScrollListener(){
     public void onScrollStateChanged(AbsListView v,int state){if(v!=list)return;boolean moved=scrolling;scrolling=state!=SCROLL_STATE_IDLE;
       if(scrolling)anchor++;else if(moved){Feed f=feed;ui.post(()->{if(alive&&v==list&&feed==f&&!scrolling)nearTop();});}}
     public void onScroll(AbsListView v,int first,int visible,int count){if(v==list){showJump();if(scrolling&&first<=3&&feed!=null&&feed.first==0&&!olderPending)nearTop();}}
   });
   attention=action("","待确认",this::reviewNeed);attention.setTextSize(15);attention.setTextColor(blue);attention.setBackgroundColor(tint);attention.setVisibility(View.GONE);shell.addView(attention,-1,-2);
   notice=action("","查看发送提示",this::explainConflict);notice.setTextSize(14);notice.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);pad(notice,17,7);notice.setTextColor(blue);notice.setBackgroundColor(tint);notice.setVisibility(View.GONE);shell.addView(notice,-1,-2);
   attachment=action("", "移除图片",()->{if(!sending&&moving.isEmpty()){photoVersion++;page.draftImage=null;photo=null;photoUrl=null;attachment.setVisibility(View.GONE);}});attachment.setTextSize(13);attachment.setTextColor(blue);attachment.setVisibility(View.GONE);shell.addView(attachment,-1,-2);
   LinearLayout composer=box(false);GradientDrawable border=shape(sub,27);border.setStroke(dp(1),line);composer.setBackground(border);pad(composer,5,5);LinearLayout.LayoutParams composeLp=lp(-1,-2,0);composeLp.setMargins(dp(11),dp(6),dp(11),dp(10));shell.addView(composer,composeLp);
   TextView attach=action("＋","选择图片",this::pick);attach.setTextSize(24);composer.addView(attach);input=new EditText(this);input.setTextSize(16);input.setTextColor(ink);input.setHintTextColor(dim);input.setBackground(null);input.setMaxLines(5);input.setMinLines(1);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(50000)});input.setHint("给 Codex 发消息");pad(input,3,7);composer.addView(input,lp(0,-2,1));
   send=action("↑","发送",this::submit);send.setTextSize(21);send.setTypeface(Typeface.DEFAULT_BOLD);send.setBackground(shape(blue,25));send.setTextColor(tone(Color.WHITE,0xff103229));composer.addView(send,dp(46),dp(46));
 }
 void update(String note){
   if(shell==null)return;title.setText(name);if(note!=null)sessionStatus=note;
   if(settingsStatus!=null)settingsStatus.setText(settingsSummary());
   String actionLabel=deciding?"正在提交决定…":need!=null?"unknown".equals(str(need,"state"))?"结果未确认 · 点此核对":"等待确认 · 点此查看操作":awaiting?"正在核对待办 · 点此刷新":"";
   attention.setText(actionLabel);attention.setContentDescription(actionLabel);attention.setVisibility(online&&!actionLabel.isEmpty()?View.VISIBLE:View.GONE);
   handoffButton.setVisibility(handoffEnabled&&ready&&!thread.isEmpty()?View.VISIBLE:View.GONE);
   boolean waiting="acquire".equals(moving),offer=tracking()||waiting||moving.isEmpty()&&(Delivery.UNCERTAIN.equals(page.hint)||hasConflict()&&!thread.isEmpty());
   String banner=waiting?"正在检查发送方式 · 点此取消":!moving.isEmpty()?"正在归还电脑，请稍候…":page.hint;
   if(tracking())banner=sending?"正在确认排队，请稍候…":(page.queueNote.isEmpty()?"排队结果待核对，请勿重发":page.queueNote)+" · 点此查看";
   notice.setText(banner);notice.setContentDescription(banner);notice.setClickable(offer);notice.setFocusable(offer);notice.setVisibility(banner.isEmpty()?View.GONE:View.VISIBLE);
   String s=(!online||failed)?(page.loaded?"本地记录 · ":"")+sessionStatus:archiving?"正在归档…":stopping?"正在停止…":awaiting?"等待确认":forking?"正在创建分支…":sending?(pending!=null&&pending.state==Delivery.State.QUEUED?"已排队，等待确认…":"正在发送…"):busy?"正在回复…":loading?(page.loaded?"更新中…":"读取历史…"):ready?"已连接":"正在同步…";
   if(feed!=null&&page.rows.isEmpty())feed.notifyDataSetChanged();status.setText("●  "+s+"  ·  "+label(cwd));status.setTextColor(!online||failed?dim:blue);send.setText(sending||stopping||deciding||archiving||!moving.isEmpty()?"…":tracking()?"⋯":busy?"■":"↑");send.setContentDescription(tracking()?"查看排队状态":busy?"停止回复":"发送");send.setAlpha(!tracking()&&moving.isEmpty()&&online&&ready&&!sending&&(page.loaded||busy||!loading&&!failed)?1f:.4f);input.setEnabled(!sending&&!archiving);
 }
 void newChat(){if(!online||dirs.isEmpty()){toast("请先连接电脑");return;}if(dirs.size()==1){choose(new Chat("",dirs.get(0),"新对话",0),false);return;}
   String[] paths=dirs.toArray(new String[0]);String[] labels=new String[paths.length];for(int i=0;i<labels.length;i++)labels[i]=label(paths[i]);new AlertDialog.Builder(this).setTitle("在哪个工作区新建？").setItems(labels,(d,i)->choose(new Chat("",paths[i],"新对话",0),false)).show();}
 void hidePanel(){if(panel!=null){root.removeView(panel);panel=null;}settingsStatus=null;drawer=null;folders=null;}
 void menu(){
   if("acquire".equals(moving))abortProbe("已取消检查，草稿未发送");
   getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);hidePanel();panel=box(false);panel.setBackgroundColor(0x66121a23);panel.setOnClickListener(v->hidePanel());root.addView(panel,-1,-1);
   LinearLayout b=box(true);b.setBackgroundColor(bg);b.setClickable(true);panel.addView(b,Math.min(dp(380),Math.round(root.getWidth()*.9f)),-1);LinearLayout top=box(false);pad(top,11,9);TextView h=text("工作区",21,ink,true);pad(h,6,0);top.addView(h,lp(0,-2,1));top.addView(action("刷新","刷新会话列表",this::refreshList));top.addView(action("×","关闭",this::hidePanel));b.addView(top,-1,-2);rule(b);
   folders=new ScrollView(this);drawer=box(true);pad(drawer,11,13);folders.addView(drawer,-1,-2);b.addView(folders,lp(-1,0,1));rule(b);
   TextView archived=action("已归档 · 恢复会话","查看已归档会话",this::archives);archived.setTextSize(14);archived.setTextColor(blue);b.addView(archived,-1,-2);
   TextView set=action("设置","设置",this::settings);set.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);set.setCompoundDrawablesWithIntrinsicBounds(R.drawable.tune,0,0,0);set.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(dim));set.setCompoundDrawablePadding(dp(10));pad(set,20,15);b.addView(set,-1,-2);drawFolders();if(online&&SystemClock.elapsedRealtime()-lastList>30000)browse();
 }
 void drawFolders(){
   if(drawer==null)return;int y=folders.getScrollY();drawer.removeAllViews();drawer.addView(button("＋  新对话",this::newChat),-1,-2);
   String hint=!online?(connecting?"正在连接电脑…":"离线 · 检查 Tailscale 后点刷新")+(all.isEmpty()?"\n尚未加载工作区":"\n显示本机缓存，连接后可打开"):!syncing.isEmpty()?"同步中 · 还剩 "+syncing.size()+" 个工作区":!stale.isEmpty()?"部分列表未更新 · 已保留本地记录，点刷新重试":"长按会话可重命名或移至归档";
   TextView state=text(hint,13,dim,false);pad(state,8,10);drawer.addView(state,-1,-2);
   List<Chat> ordered=new ArrayList<>(all.values());Collections.sort(ordered,(a,b)->Long.compare(b.time,a.time));
   for(String dir:dirs){boolean closed=collapsed.contains(dir);int count=0;for(Chat c:ordered)if(dir.equals(c.cwd))count++;
     TextView section=action((closed?"›   ":"⌄   ")+label(dir)+"   ·   "+(syncing.contains(dir)?"同步中":stale.contains(dir)?"未同步":String.valueOf(count)),label(dir),()->{if(!collapsed.remove(dir))collapsed.add(dir);drawFolders();});section.setTextColor(blue);section.setTypeface(Typeface.DEFAULT_BOLD);section.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);section.setTextSize(15);pad(section,7,15);drawer.addView(section,-1,-2);if(closed)continue;
     for(Chat c:ordered){if(!dir.equals(c.cwd))continue;String caption=(waitingIds.contains(c.id)?"待确认 · ":"")+cut(c.name.replace('\n',' '),26)+"\n"+Controls.suffix(c.id);
       TextView row=action(caption,caption,()->choose(c,false));int breakAt=caption.lastIndexOf('\n');SpannableString styled=new SpannableString(caption);styled.setSpan(new android.text.style.RelativeSizeSpan(.78f),breakAt+1,caption.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);styled.setSpan(new android.text.style.ForegroundColorSpan(dim),breakAt+1,caption.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);row.setText(styled);row.setOnLongClickListener(v->{manage(c);return true;});row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);row.setMaxLines(3);row.setEllipsize(TextUtils.TruncateAt.END);row.setTextSize(15);pad(row,15,11);if(c.id.equals(thread)){row.setBackground(shape(tint,14));row.setTextColor(blue);}drawer.addView(row,-1,-2);}
     if(cursors.containsKey(dir)){TextView next=action("更多会话","更多会话",()->more(dir));next.setTextSize(13);next.setTextColor(dim);drawer.addView(next,-1,-2);}
   }
   ScrollView f=folders;f.post(()->f.scrollTo(0,y));
 }
 TextView iconAction(int icon,String desc,Runnable fn){
   TextView t=action("",desc,fn);t.setMinWidth(dp(48));t.setMinHeight(dp(48));pad(t,12,12);
   t.setCompoundDrawablesWithIntrinsicBounds(icon,0,0,0);
   t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(ink));
   return t;
 }
 LinearLayout group(LinearLayout body,String caption){
   TextView title=text(caption,13,blue,true);title.setPadding(dp(5),dp(20),0,dp(9));body.addView(title,-1,-2);
   LinearLayout group=box(true);group.setBackground(shape(sub,19));pad(group,16,2);body.addView(group,-1,-2);return group;
 }
 void option(LinearLayout group,String label,String detail,View end,Runnable tap,boolean warning){
   LinearLayout row=box(false);row.setMinimumHeight(dp(56));pad(row,0,13);
   LinearLayout words=box(true);words.setPadding(0,0,dp(12),0);
   words.addView(text(label,16,warning?tone(0xffad332c,0xffffa7a1):ink,false),-1,-2);
   if(!detail.isEmpty()){
     TextView note=text(detail,13,dim,false);note.setPadding(0,dp(5),0,0);note.setLineSpacing(dp(2),1f);words.addView(note,-1,-2);
   }
   row.addView(words,lp(0,-2,1));row.addView(end,-2,-2);
   if(tap!=null){
     row.setFocusable(true);row.setOnClickListener(v->tap.run());
     row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(tone(0x16006d60,0x2273dfc5)),null,shape(Color.WHITE,10)));
   }
   group.addView(row,-1,-2);
 }
 void toggle(LinearLayout group,String label,String detail,String key,boolean value,Consumer<Boolean> change){
   Switch sw=new Switch(this);sw.setChecked(value);sw.setContentDescription(label);
   int[][] states={{android.R.attr.state_checked},{}};
   sw.setThumbTintList(new android.content.res.ColorStateList(states,new int[]{blue,tone(0xff69787b,0xffb8c3c4)}));
   sw.setTrackTintList(new android.content.res.ColorStateList(states,new int[]{tone(0xff99d8ca,0xff39766d),tone(0xffc5d0d0,0xff536164)}));
   sw.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean(key,on).apply();change.accept(on);});
   option(group,label,detail,sw,sw::toggle,false);
 }
 String settingsSummary(){return "2.1 Beta 5  ·  "+(online?"已连接电脑":connecting?"连接中…":"未连接电脑");}
 void settings(){
   hidePanel();panel=box(true);panel.setBackgroundColor(bg);panel.setClickable(true);root.addView(panel,-1,-1);
   LinearLayout header=box(false);pad(header,9,6);
   TextView h=text("设置",23,ink,true);pad(h,9,0);header.addView(h,lp(0,-2,1));
   TextView done=action("完成","关闭设置",this::hidePanel);done.setTextColor(blue);pad(done,12,6);header.addView(done);panel.addView(header,-1,-2);
   ScrollView scroller=new ScrollView(this);LinearLayout body=box(true);pad(body,16,5);scroller.addView(body,-1,-2);panel.addView(scroller,lp(-1,0,1));
   LinearLayout hero=box(false);hero.setBackground(shape(tint,19));pad(hero,16,16);
   ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.mark);hero.addView(mark,dp(44),dp(44));
   LinearLayout brand=box(true);pad(brand,13,0);brand.addView(text("随行 · Suixing",18,ink,true));
   settingsStatus=text(settingsSummary(),13,blue,false);settingsStatus.setPadding(0,dp(4),0,0);brand.addView(settingsStatus);
   hero.addView(brand,lp(0,-2,1));body.addView(hero,-1,-2);
   LinearLayout route=group(body,"消息发送");
   toggle(route,"一键排队","电脑占用原会话时，点发送即可排队。关闭后每次询问。","autoQueue",autoQueue(),on->{});
   rule(route);
   TextView suffix=text(Controls.suffix(device),15,ink,true);suffix.setTypeface(Typeface.MONOSPACE);
   option(route,"本机编号末尾","用于电脑端授权",suffix,null,false);
   TextView policy=text("排队仅限纯文字，沿用电脑权限，可能延后执行。审批和停止请在电脑操作。",13,dim,false);policy.setLineSpacing(dp(2),1f);policy.setPadding(dp(5),dp(9),dp(5),0);body.addView(policy,-1,-2);
   LinearLayout display=group(body,"阅读与隐私");
   toggle(display,"折叠工具记录","","fold",fold,on->{fold=on;for(Row r:page.rows)r.expanded=null;if(feed!=null)feed.notifyDataSetChanged();});rule(display);
   toggle(display,"允许截图","","screens",prefs.getBoolean("screens",true),on->secure(!on));rule(display);
   option(display,"排版预览","",text("›",22,dim,false),reader::preview,false);
   LinearLayout data=group(body,"诊断与存储");
   option(data,"读取诊断","",text("›",22,dim,false),this::diagnostics,false);rule(data);
   option(data,"清除本地历史缓存","",text("›",22,dim,false),this::confirmClear,true);
   TextView foot=text("外观跟随系统   ·   本地缓存已加密",12,dim,false);pad(foot,0,22);foot.setGravity(Gravity.CENTER);body.addView(foot,-1,-2);
 }
 void confirmClear(){
   new AlertDialog.Builder(this).setTitle("清除本地历史缓存？").setMessage("只清理这台手机上的文字和图片缓存，不删除电脑会话或配对信息。下次打开时会重新读取历史。")
     .setNegativeButton("取消",null).setPositiveButton("清除",(d,k)->{
       reader.clear();cacheEpoch++;pictures.reset(false);failedPhotos.evictAll();manualPhotos=true;disk.execute(store::clear);photoDisk.execute(photoStore::clear);thumbs.evictAll();cache.clear();
       if(!thread.isEmpty())cache.put(scope(),page);if(feed!=null)feed.notifyDataSetChanged();toast("已清除本地缓存，当前页面仍保留");
     }).show();
 }
 void stash(){if(input!=null){page.draft=input.getText().toString();page.draftImage=photo;}if(list!=null&&list.getChildCount()>0&&feed!=null&&list.getAdapter()==feed){if(atBottom()){page.pos=page.savedFirst=-1;}else{page.savedFirst=feed.first;page.pos=list.getFirstVisiblePosition();page.offset=list.getChildAt(0).getTop()-list.getPaddingTop();}}}
 boolean atBottom(){int n=list.getChildCount();return n==0||list.getLastVisiblePosition()>=list.getCount()-1&&list.getChildAt(n-1).getBottom()<=list.getHeight()+dp(22);}
 void showPage(){anchor++;scrolling=false;streaming=null;ui.removeCallbacks(render);scheduled=false;feed=new Feed();list.setAdapter(feed);if(page.pos>=0)list.setSelectionFromTop(Math.min(feed.getCount()-1,page.pos),page.offset);else bottom();measureFrame();}
 void showJump(){if(jump!=null && list!=null)jump.setVisibility(list.canScrollVertically(1)?View.VISIBLE:View.GONE);}
 void keepEnd(View view){if(list!=null && view.isAttachedToWindow() && !scrolling && atBottom())bottom();}
 void bottom(){
   final Feed f=feed;final ListView target=list;if(f==null||target==null)return;
   int stamp=++anchor;
   target.post(()->{
     if(stamp!=anchor||f!=feed||target!=list||!alive)return;
     // Measure the final row first; its height can exceed an entire screen.
     int lastPos=f.getCount()-1;View current=target.getChildAt(lastPos-target.getFirstVisiblePosition());
     int offset=current==null?0:Math.min(0,target.getHeight()-target.getPaddingTop()-target.getPaddingBottom()-current.getHeight());
     target.setSelectionFromTop(lastPos,offset);
     target.postOnAnimation(()->alignEnd(target,f,stamp,2));
   });
 }
 void alignEnd(ListView target,Feed f,int stamp,int retry){
   if(stamp!=anchor||target!=list||f!=feed||!alive)return;
   int index=f.getCount()-1-target.getFirstVisiblePosition();View last=target.getChildAt(index);
   if(last!=null && last.getBottom()>target.getHeight()-target.getPaddingBottom()){
     int top=target.getHeight()-target.getPaddingTop()-target.getPaddingBottom()-last.getHeight();
     target.setSelectionFromTop(f.getCount()-1,Math.min(0,top));
   }
   if(retry>0 && (last==null||target.isLayoutRequested()))target.postOnAnimation(()->alignEnd(target,f,stamp,retry-1));
   showJump();
 }
 void finishStream(){if(streaming!=null){streaming=null;ui.removeCallbacks(render);scheduled=false;render.run();}}
 final Runnable render=()->{scheduled=false;if(list==null||feed==null)return;boolean follow=!scrolling&&atBottom();feed.notifyDataSetChanged();if(follow)bottom();};
 void changed(boolean jump){page.edits++;page.revision="";if(jump){feed.notifyDataSetChanged();bottom();}else if(!scheduled){scheduled=true;ui.postDelayed(render,48);}}
 static class Bound {final Row row;final String snapshot;Bound(Row r){row=r;snapshot=r.text;}}
 class Feed extends BaseAdapter {
   int first=page.savedFirst>=0&&page.savedFirst<page.rows.size()?page.savedFirst:start(page.rows,page.limit),count=currentCount();
   boolean header(){return first>0||page.before>0;}
   int currentCount(){return Math.max(1,page.rows.size()-first+(header()?1:0));}
   public int getCount(){return count;}
   public void notifyDataSetChanged(){count=currentCount();super.notifyDataSetChanged();}
   public Object getItem(int pos){return pos;}public long getItemId(int pos){return pos;}
   public boolean isEnabled(int p){return false;}public boolean areAllItemsEnabled(){return false;}
   public View getView(int pos,View convert,ViewGroup parent){
     LinearLayout outer=box(true);pad(outer,2,5);
     if(page.rows.isEmpty()){TextView empty=text(thread.isEmpty()?"想聊点什么？":failed?"未能读取历史，点顶部重试":!online?(connecting?"正在连接电脑…":"离线 · 暂无本地记录"):loading?"读取历史…":"暂无消息",16,dim,false);empty.setGravity(Gravity.CENTER);pad(empty,3,58);outer.addView(empty,-1,-2);return outer;}
     if(header()&&pos==0){TextView more=action("↑   查看更早的消息","查看更早的消息",()->expandOlder(true));more.setTextSize(13);more.setTextColor(blue);outer.addView(more,-1,-2);return outer;}
     Row r=page.rows.get(first+pos-(header()?1:0));
     if(r.kind==BOT && r!=streaming && convert!=null && convert.getTag() instanceof Bound && ((Bound)convert.getTag()).row==r && ((Bound)convert.getTag()).snapshot==r.text)return convert;
     if(r.kind==IMAGE){renderPhoto(outer,r);return outer;}
     if(r.kind==TOOLS){boolean open=r.expanded==null?!fold:r.expanded;TextView tool=action((open?"⌄  ":"›  ")+r.count+" 项工具操作","展开或收起工具记录",()->{r.expanded=!open;notifyDataSetChanged();});tool.setTextColor(dim);tool.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);tool.setTextSize(13);outer.addView(tool,-1,-2);if(!open)return outer;}
     if(r.kind==BOT){TextView head=text("Codex",14,ink,true);android.graphics.drawable.Drawable logo=getDrawable(R.drawable.mark);logo.setBounds(0,0,dp(22),dp(22));head.setCompoundDrawables(logo,null,null,null);head.setCompoundDrawablePadding(dp(8));pad(head,1,8);outer.addView(head);reader.actions(head,r.text);
       if(r==streaming)reader.plain(outer,r.text);
       else {reader.render(outer,r.text);outer.setTag(new Bound(r));}
       return outer;
     }
     boolean mine=r.kind==USER;TextView content=text(r.text,r.kind==INFO||r.kind==TOOLS?13:16,r.kind==INFO?dim:ink,false);if(mine)reader.actions(content,r.text);else content.setTextIsSelectable(true);content.setLineSpacing(dp(3),1.08f);
     if(mine){outer.setGravity(Gravity.END);content.setMaxWidth((int)(root.getWidth()*.84));content.setBackground(shape(tint,18));pad(content,15,11);}else if(r.kind==TOOLS){content.setTypeface(Typeface.MONOSPACE);content.setBackground(shape(sub,12));pad(content,10,10);}else pad(content,2,2);
     outer.addView(content,mine?-2:-1,-2);return outer;
   }
 }
 void renderPhoto(LinearLayout outer,Row row){
   FrameLayout frame=new FrameLayout(this){
     protected void onMeasure(int ws,int hs){
       int width=MeasureSpec.getSize(ws),height=dp(110);
       ImageView image=(ImageView)getChildAt(1);
       if(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable){
         Bitmap b=((android.graphics.drawable.BitmapDrawable)image.getDrawable()).getBitmap();
         int[] fit=Reading.fit(width,Math.min(dp(520),(int)(getResources().getDisplayMetrics().heightPixels*.62)),b.getWidth(),b.getHeight());
         width=fit[0];height=fit[1];
       }
       super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
     }
   };frame.setBackground(shape(sub,15));frame.setClipToOutline(true);
   LinearLayout.LayoutParams frameLp=lp(-2,-2,0);frameLp.gravity=Gravity.CENTER_HORIZONTAL;outer.addView(frame,frameLp);
   TextView label=text("图片加载中…",13,dim,false);label.setGravity(Gravity.CENTER);frame.addView(label,-1,-1);
   ImageView im=new ImageView(this);im.setContentDescription("查看图片");im.setScaleType(ImageView.ScaleType.FIT_CENTER);frame.addView(im,-1,-1);im.setTag(label);
   // Rebinding a visible image during streaming should not flash a placeholder.
   String key=photoKey(row);Bitmap cached=thumbs.get(key);
   if(cached!=null){memoryHits++;displayPhoto(im,cached);return;}
   Long retryAfter=failedPhotos.get(key);
   if(manualPhotos||retryAfter!=null&&clock()<retryAfter){
     label.setText(manualPhotos?"点按加载图片":"图片未加载 · 点此重试");im.setOnClickListener(v->loadPhoto(im,row));return;
   }
   // Join immediately so an in-flight result cannot miss a freshly rebound view.
   Picture pending=pictures.get(key);if(pending!=null){pending.watch(im);return;}
   int v=version,g=cacheEpoch;
   // Only delay misses. Ignore transient rows measured while anchoring the list.
   im.postOnAnimation(()->{
     if(alive&&v==version&&g==cacheEpoch&&im.isAttachedToWindow())loadPhoto(im,row);
   });
 }
 String photoKey(Row row){
   return scope()+"\0img:"+(reference(row.text)?row.text:"inline:"+System.identityHashCode(row));
 }
 static final class Picture {
   final String key;final Row row;final long started=clock();int attempts;
   final ArrayList<java.lang.ref.WeakReference<ImageView>> views=new ArrayList<>();
   Picture(String key,Row row){this.key=key;this.row=row;}
   void watch(ImageView im){
     views.removeIf(ref->ref.get()==null);views.add(new java.lang.ref.WeakReference<>(im));
   }
   boolean visible(){
     for(java.lang.ref.WeakReference<ImageView> ref:views){ImageView im=ref.get();if(im!=null&&im.isAttachedToWindow())return true;}
     return false;
   }
 }
 boolean current(Picture job){return alive&&shell!=null&&pictures.get(job.key)==job;}
 void loadPhoto(ImageView im,Row row){
   String key=photoKey(row);Bitmap cached=thumbs.get(key);
   if(cached!=null){memoryHits++;displayPhoto(im,cached);return;}
   failedPhotos.remove(key);TextView label=(TextView)im.getTag();label.setText("图片加载中…");im.setOnClickListener(null);
   Picture pending=pictures.get(key);if(pending!=null){pending.watch(im);return;}
   Picture job=new Picture(key,row);job.watch(im);pictures.add(key,job);
   if(!reference(row.text)){decodePhoto(job,row.text,false);return;}
   photoDisk.execute(()->{
     try{
       byte[] raw=photoStore.getBytes(key);
       if(raw!=null){
         Bitmap pic=decode(raw,1700);ui.post(()->finishPhoto(job,pic,"磁盘"));return;
       }
       // Beta 4 stored data URLs alongside text. Promote only after successful decode.
       String legacy=store.get(key);
       if(legacy!=null){decodeData(job,legacy,true,"旧缓存");return;}
     }catch(Exception|OutOfMemoryError bad){/* A corrupt entry is a miss, not a permanent failure. */}
     ui.post(()->queuePhoto(job));
   });
 }
 void queuePhoto(Picture job){
   if(!current(job))return;
   if(!online||!compact||(!ready&&failed)){finishPhoto(job,null,!online?"离线 · 图片尚未缓存":"会话未就绪 · 点此重试");return;}
   pictures.enqueue(job);pumpPhotos();
 }
 void pumpPhotos(){
   if(!alive||!online||!ready)return;
   Picture next;
   while((next=pictures.next())!=null){
     final Picture job=next;
     if(!current(job)||!job.visible()){pictures.finish(job.key,job);continue;}
     String id=thread,ref=job.row.text;job.attempts++;photoRequests++;
     wire.ask("pocket:history",obj("cwd",cwd,"threadId",id,"image",ref),25000,a->ui.post(()->{
       if(!current(job)){pictures.release(job);pumpPhotos();return;}
       if(!a.optBoolean("ok")){
         boolean timeout=a.optBoolean("ackTimeout");
         if(job.attempts==1&&job.visible()&&(timeout||"history unavailable".equals(str(a,"error")))){
           pictures.release(job);ui.postDelayed(()->queuePhoto(job),800);pumpPhotos();return;
         }
         finishPhoto(job,null,timeout?"图片请求超时 · 点此重试":"电脑未返回图片 · 可点顶部刷新会话");return;
       }
       String data=str(a,"url");
       if(!str(a,"threadId").equals(id)||!ref.equals(str(a,"image"))||data.length()>8*1024*1024+32||!data.startsWith("data:image/")){
         finishPhoto(job,null,"图片数据无效 · 点此重试");return;
       }
       decodePhoto(job,data,true);
     }));
   }
 }
 void decodePhoto(Picture job,String data,boolean remote){
   photoDisk.execute(()->{
     try{decodeData(job,data,remote,remote?"电脑":"消息内嵌");}
     catch(Exception|OutOfMemoryError bad){ui.post(()->finishPhoto(job,null,"图片解码失败 · 点此重试"));}
   });
 }
 void decodeData(Picture job,String data,boolean save,String source)throws IOException{
   byte[] raw=Base64.decode(data.substring(data.indexOf(',')+1),Base64.DEFAULT);
   Bitmap pic=decode(raw,1700);
   ui.post(()->{
     // A clear/re-pair invalidates the job before it can schedule a late write.
     if(!current(job)){pictures.release(job);pumpPhotos();return;}
     if(save)photoDisk.execute(()->{
       try{photoStore.putBytes(job.key,raw);}catch(Exception|OutOfMemoryError bad){ui.post(()->{if(alive)photoWriteErrors++;});}
     });
     finishPhoto(job,pic,source);
   });
 }
 void finishPhoto(Picture job,Bitmap pic,String status){
   boolean accept=current(job);pictures.finish(job.key,job);
   if(accept){
     if(pic==null&&ready&&online)failedPhotos.put(job.key,clock()+12000);
     photoStat=status+" · "+(clock()-job.started)+" ms";
     if(pic!=null){thumbs.put(job.key,pic);if(status.equals("磁盘")||status.equals("旧缓存"))diskHits++;}
     for(java.lang.ref.WeakReference<ImageView> ref:job.views){
       ImageView im=ref.get();if(im==null||!im.isAttachedToWindow())continue;
       if(pic!=null)displayPhoto(im,pic);
       else{((TextView)im.getTag()).setText(status);im.setOnClickListener(v->loadPhoto(im,job.row));}
     }
   }
   pumpPhotos();
 }
 void displayPhoto(ImageView im,Bitmap pic){
   keepEnd(im);((TextView)im.getTag()).setVisibility(View.GONE);im.setImageBitmap(pic);im.setOnClickListener(v->zoom(pic));
 }
 static Bitmap decode(byte[] bytes,int max)throws IOException{
   BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);if(o.outWidth<=0||o.outHeight<=0||o.outHeight>50000||o.outWidth>50000)throw new IOException();o.inSampleSize=1;
   while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>max)o.inSampleSize*=2;o.inJustDecodeBounds=false;Bitmap b=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);if(b==null)throw new IOException();return b;
 }
 void zoom(Bitmap pic){
   Dialog d=new Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);if(!prefs.getBoolean("screens",true))d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   LinearLayout b=box(true);b.setBackgroundColor(0xff111318);TextView close=action("×   关闭图片","关闭图片",d::dismiss);close.setTextColor(Color.WHITE);b.addView(close);
   ImageView im=new ImageView(this);im.setImageBitmap(pic);im.setScaleType(ImageView.ScaleType.MATRIX);b.addView(im,lp(-1,0,1));Matrix mat=new Matrix();
   Runnable reset=()->{mat.setRectToRect(new RectF(0,0,pic.getWidth(),pic.getHeight()),new RectF(0,0,im.getWidth(),im.getHeight()),Matrix.ScaleToFit.CENTER);im.setImageMatrix(mat);};
   float[] factor={1f};ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){public boolean onScale(ScaleGestureDetector g){float next=Math.max(1,Math.min(7,factor[0]*g.getScaleFactor()));mat.postScale(next/factor[0],next/factor[0],g.getFocusX(),g.getFocusY());factor[0]=next;im.setImageMatrix(mat);if(next==1)reset.run();return true;}});
   GestureDetector touch=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){public boolean onDown(MotionEvent ev){return true;}public boolean onScroll(MotionEvent a,MotionEvent e,float x,float y){if(!pinch.isInProgress()&&factor[0]>1){mat.postTranslate(-x,-y);im.setImageMatrix(mat);}return true;}public boolean onDoubleTap(MotionEvent e){if(factor[0]>1){reset.run();factor[0]=1;}else{mat.postScale(2.5f,2.5f,e.getX(),e.getY());factor[0]=2.5f;im.setImageMatrix(mat);}return true;}});
   im.setOnTouchListener((v,e)->{pinch.onTouchEvent(e);touch.onTouchEvent(e);return true;});d.setContentView(b);d.show();im.post(reset);
 }
 void pick(){if(sending||!moving.isEmpty()||!ready||loading&&!page.loaded)return;try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),9);}catch(Exception e){toast("无法打开图片选择器");}}
 protected void onActivityResult(int c,int code,Intent result){super.onActivityResult(c,code,result);if(c!=9||code!=RESULT_OK||result==null||input==null)return;Uri uri=result.getData();if(uri==null||!"content".equals(uri.getScheme()))return;
   int v=++photoVersion;page.draftImage=null;attachment.setText("读取图片中…  ×");attachment.setVisibility(View.VISIBLE);photo=null;photoUrl=null;
   worker.execute(()->{try(InputStream in=getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
     byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1){if(out.size()+n>10485760)throw new IOException();out.write(buf,0,n);}Bitmap bitmap=decode(out.toByteArray(),2200);out.reset();bitmap.compress(Bitmap.CompressFormat.JPEG,90,out);bitmap.recycle();String data=Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
     ui.post(()->{if(alive&&photoVersion==v){photo=obj("name","photo.jpg","mimeType","image/jpeg","data",data);photoUrl="data:image/jpeg;base64,"+data;attachment.setText("已选 1 张图片   ×");}});
   }catch(Exception err){ui.post(()->{if(alive&&photoVersion==v){attachment.setVisibility(View.GONE);toast("请选择 10 MB 以内的有效图片");}});}});
 }
 protected void onResume(){super.onResume();foreground=true;presence(true);watchQueue();if(online&&ready){if(busy&&!sending&&!deciding&&!stopping)refreshStatus();else syncNeeds();}if(online&&drawer!=null&&clock()-lastList>30000)browse();if(online&&ready&&compact&&!loading&&!busy&&!sending&&!thread.isEmpty()&&pausedAt>0&&SystemClock.elapsedRealtime()-pausedAt>5000){loading=true;failed=false;update(null);historyRequest(version,true);}if((shell!=null||retry>0)&&!online&&!connecting&&camera==null)login();}
 protected void onStop(){presence(false);super.onStop();}
 protected void onPause(){if("acquire".equals(moving))abortProbe("已取消检查，草稿未发送");else if(moving.isEmpty())handoffTicket++;pausedAt=SystemClock.elapsedRealtime();foreground=false;if(camera!=null)welcome("请重新扫码",false);super.onPause();}
 public void onBackPressed(){if(panel!=null)hidePanel();else if(camera!=null)welcome("准备配对",false);else moveTaskToBack(true);}
 protected void onDestroy(){alive=false;pictures.reset(true);clearControl();reader.clear();epoch++;stopCamera();wire.close();worker.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();}
}
