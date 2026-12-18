/* SPDX-License-Identifier: Apache-2.0
 * CSC diagnostic additions copyright 2026 Calm Sky Companion.
 * Fixed-category, owner-gated diagnostics only; never playback authority.
 */
package com.github.florent37.assets_audio_player;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import android.util.AtomicFile;

public final class CscPlaybackDiagnostics {
 public enum Event { engine_attach, engine_attach_ignored, engine_detach, engine_unregister,
  stop_player, stop_bridge_revoke, stop_guard_revoke,
  snapshot_present, snapshot_absent, snapshot_playing, snapshot_not_playing,
  snapshot_authority_valid, snapshot_authority_invalid, snapshot_owner_match, snapshot_owner_mismatch }
 private static final long RETENTION=72L*60*60*1000;
 private static final int CAPACITY=64, MAGIC=0x43534331;
 private static File file; private static BooleanSupplier eligible=()->false;
 private static boolean failed=false;
 public static synchronized boolean storageFailed(){return failed;}
 private static boolean enabled=false;
 private CscPlaybackDiagnostics() {}
 public static synchronized void bind(File target, BooleanSupplier owner) {file=target;eligible=owner;}
 private static boolean allowed(){try{return enabled&&eligible.getAsBoolean();}catch(Throwable e){return false;}}
 public static synchronized void enable(boolean requested){enabled=requested;if(!allowed())clear();}
 public static synchronized void clear(){enabled=false;failed=false;try{if(file!=null)new AtomicFile(file).delete();}catch(Exception ignored){failed=true;}}
 private static List<Map<String,Object>> read(long now) throws IOException {
  List<Map<String,Object>> rows=new ArrayList<>();if(file==null||(!file.isFile()&&!new File(file.getPath()+".bak").isFile()))return rows;
  if(file.length()>16384)throw new IOException();
  try(DataInputStream in=new DataInputStream(new AtomicFile(file).openRead())){
   if(in.readInt()!=MAGIC)throw new IOException();int count=in.readInt();if(count<0||count>CAPACITY)throw new IOException();
   for(int i=0;i<count;i++){long time=in.readLong();int ordinal=in.readInt();if(ordinal<0||ordinal>=Event.values().length)throw new IOException();
    if(time<=now&&now-time<=RETENTION){Map<String,Object> row=new HashMap<>();row.put("time",time);row.put("event","native."+Event.values()[ordinal].name());rows.add(row);}}
   if(in.read()!=-1)throw new IOException();
  }return rows;
 }
 public static synchronized void record(Event event){
  if(!allowed()){clear();return;}if(file==null)return;
  try {long now=System.currentTimeMillis();List<Map<String,Object>> rows;
   try{rows=read(now);}catch(IOException corrupt){failed=true;rows=new ArrayList<>();}
   Map<String,Object> row=new HashMap<>();row.put("time",now);row.put("event","native."+event.name());rows.add(row);
   while(rows.size()>CAPACITY)rows.remove(0);
   file.getParentFile().mkdirs();AtomicFile atomic=new AtomicFile(file);FileOutputStream raw=null;
   try {raw=atomic.startWrite();DataOutputStream out=new DataOutputStream(raw);
    out.writeInt(MAGIC);out.writeInt(rows.size());for(Map<String,Object> r:rows){out.writeLong((Long)r.get("time"));out.writeInt(Event.valueOf(((String)r.get("event")).substring(7)).ordinal());}out.flush();
    if(!allowed()){atomic.failWrite(raw);clear();return;}atomic.finishWrite(raw);
   }catch(Exception failure){failed=true;if(raw!=null)atomic.failWrite(raw);}
  }catch(Exception ignored){failed=true;}
 }
 public static synchronized List<Map<String,Object>> drain(){
  if(!allowed()){clear();return Collections.emptyList();}
  try {List<Map<String,Object>> rows=read(System.currentTimeMillis());if(!allowed()){clear();return Collections.emptyList();}new AtomicFile(file).delete();return rows;}
  catch(Exception ignored){failed=true;return Collections.emptyList();}
 }
}
