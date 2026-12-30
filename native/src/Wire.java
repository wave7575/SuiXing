package org.suixing.pocket;
import java.util.*;
import java.net.URI;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.json.*;
import io.socket.client.*;
import okhttp3.*;
import static org.suixing.pocket.Model.*;

final class Wire {
 private final OkHttpClient client=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build();
 private Socket socket;
 static final class Login {int code;String cookie="",secret="";}
 Login login(String origin,String device,String key,boolean saved)throws Exception{
   Request req=new Request.Builder().url(origin+"/auth/session").header("Origin",origin).header("X-Device-Token",device).header(saved?"X-Device-Secret":"X-Auth-Token",key).post(RequestBody.create(null,new byte[0])).build();
   try(Response r=client.newCall(req).execute()){
     Login result=new Login();result.code=r.code();if(result.code==201){
       result.cookie=r.header("Set-Cookie","").split(";",2)[0];result.secret=str(new JSONObject(r.body().string()),"deviceSecret");
       if(!result.cookie.contains("="))throw new java.io.IOException("no session");
     }return result;
   }
 }
 void connect(String origin,String device,String cookie,Consumer<JSONObject> event,Runnable dropped){
   close(); IO.Options opt=new IO.Options();opt.forceNew=true;opt.reconnection=false;opt.timeout=15000;
   opt.auth=Collections.singletonMap("deviceToken",device);opt.transports=new String[]{"websocket"};
   opt.callFactory=client;opt.webSocketFactory=client;opt.extraHeaders=new HashMap<>();
   opt.extraHeaders.put("Cookie",Collections.singletonList(cookie));opt.extraHeaders.put("Origin",Collections.singletonList(origin));
   opt.extraHeaders.put("User-Agent",Collections.singletonList("Suixing/2.1-beta5 Android"));
   Socket s=IO.socket(URI.create(origin),opt);socket=s;
   s.on("agent:event",a->{if(a.length>0&&a[0] instanceof JSONObject)event.accept((JSONObject)a[0]);});
   s.on(Socket.EVENT_DISCONNECT,a->dropped.run());s.on(Socket.EVENT_CONNECT_ERROR,a->dropped.run());s.connect();
 }
 void ask(String name,JSONObject data,Consumer<JSONObject> answer){ask(name,data,35000,answer);}
 void ask(String name,JSONObject data,int timeout,Consumer<JSONObject> answer){
   if(socket==null||!socket.connected()){answer.accept(obj("ok",false,"error","连接已断开"));return;}
   socket.emit(name,new Object[]{data},new AckWithTimeout(timeout){
     public void onSuccess(Object... a){answer.accept(a.length>0&&a[0] instanceof JSONObject?(JSONObject)a[0]:obj("ok",false));}
     public void onTimeout(){answer.accept(obj("ok",false,"error","请求超时，请刷新会话确认状态","ackTimeout",true));}
   });
 }
 void close(){if(socket!=null){socket.off();socket.disconnect();socket=null;}}
}
