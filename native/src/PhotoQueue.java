package org.suixing.pocket;
import java.util.*;

// UI thread only. Keep two gateway slots available for history and pagination.
// Identity (not just the image key) distinguishes old replies after a reselect.
final class PhotoQueue<T> {
 private final Map<String,T> pending=new HashMap<>();
 private final ArrayDeque<T> waiting=new ArrayDeque<>();
 private final Set<T> active=Collections.newSetFromMap(new IdentityHashMap<T,Boolean>());
 T get(String key){return pending.get(key);}
 void add(String key,T job){pending.put(key,job);}
 void enqueue(T job){waiting.addLast(job);}
 T next(){
   if(active.size()>=2||waiting.isEmpty())return null;
   T job=waiting.removeFirst();active.add(job);return job;
 }
 void release(T job){active.remove(job);}
 void finish(String key,T job){if(get(key)==job)pending.remove(key);release(job);}
 // In-flight requests still occupy their slots until acknowledged or disconnected.
 void reset(boolean disconnected){pending.clear();waiting.clear();if(disconnected)active.clear();}
}
