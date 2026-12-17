/*
 * SPDX-License-Identifier: Apache-2.0
 * Original player copyright 2019 Florent37; see repository LICENSE.
 * CSC additions copyright 2026 Calm Sky Companion.
 * Modified by Calm Sky Companion, 15 December 2026:
 * scoped Android playback authority and absolute expiry enforcement.
 */
package com.github.florent37.assets_audio_player;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

/** Local-only integration candidate. No disk persistence or wall-clock authority. */
public final class CscPlaybackGuard {
  public static final String PLAYER = "csc-protected-audio-v1";
  private static final long DAY=86400000L, WEEK=7*DAY;
  private static final Handler handler=new Handler(Looper.getMainLooper());
  private static Context context;
  private static Runnable stop;
  private static PowerManager.WakeLock wake;
  private static String uid, proof, content, version, source;
  private static long boot=-1, until=0, sequence=0;
  private static boolean local=false, playing=false;
  private static final Runnable expiry=()->{ if (!allowed(PLAYER)) return; schedule(); };
  private CscPlaybackGuard() {}

  public static synchronized void attach(String id, Context app, Runnable stopper) {
    if(!PLAYER.equals(id))return;
    context=app.getApplicationContext(); stop=stopper;
  }
  private static long bootNow() {
    try {return Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT);}
    catch(Exception e){return -1;}
  }
  // MainActivity method channel must pass values only from verified Dart proof.
  // Expiry is an absolute elapsedRealtime deadline, never a resettable duration.
  public static synchronized boolean arm(String owner,String authority,String recording,String generation,
      String resolvedSource,long expectedBoot,long absoluteExpiry,boolean downloaded) {
    if(context==null || stop==null || owner==null || owner.isEmpty() || authority==null || authority.isEmpty() ||
       recording==null || !recording.matches("[A-Za-z0-9_-]{1,100}") || generation==null ||
       !generation.matches("[1-9][0-9]{0,29}") || resolvedSource==null || resolvedSource.isEmpty())return false;
    long now=SystemClock.elapsedRealtime(),left=absoluteExpiry-now;
    if(expectedBoot<0||expectedBoot!=bootNow()||left<=0||left>(downloaded?WEEK:DAY))return false;
    // Replaying the same proof must never restart its original deadline.
    if(owner.equals(uid)&&authority.equals(proof)&&recording.equals(content)&&generation.equals(version))
      absoluteExpiry=Math.min(absoluteExpiry,until);
    if(absoluteExpiry<=now)return false;
    revoke();
    uid=owner;proof=authority;content=recording;version=generation;source=resolvedSource;
    boot=expectedBoot;until=absoluteExpiry;local=downloaded;sequence++;
    schedule();return true;
  }
  public static synchronized boolean matches(String owner,String recording,String generation) {
    return owner!=null&&owner.equals(uid)&&recording!=null&&recording.equals(content)&&
      generation!=null&&generation.equals(version)&&allowed(PLAYER);
  }
  public static synchronized long ticket(String id,String path) {
    return allowed(id)&&PLAYER.equals(id)&&path!=null&&path.equals(source)?sequence:-1;
  }
  public static synchronized boolean publish(String id,long ticket,String path) {
    return !PLAYER.equals(id)||(ticket==sequence&&ticket>=0&&path!=null&&path.equals(source)&&allowed(id));
  }
  public static synchronized boolean allowed(String id) {
    if(!PLAYER.equals(id))return true;
    if(uid==null||boot<0||boot!=bootNow()||SystemClock.elapsedRealtime()>=until){revoke();return false;}
    return true;
  }
  public static synchronized void started(String id) {
    if(!PLAYER.equals(id)||!allowed(id))return;
    playing=true;
    if(wake==null){PowerManager pm=(PowerManager)context.getSystemService(Context.POWER_SERVICE);
      wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"CSC:authorisedAudio");wake.setReferenceCounted(false);}
    if(!wake.isHeld())wake.acquire(Math.max(1,until-SystemClock.elapsedRealtime()));
    schedule();
  }
  public static synchronized void paused(String id) {
    if(!PLAYER.equals(id))return;playing=false;if(wake!=null&&wake.isHeld())wake.release();
  }
  public static synchronized void revoke() {
    if(uid!=null)CscPlaybackDiagnostics.record(CscPlaybackDiagnostics.Event.stop_guard_revoke);
    boolean had=uid!=null;uid=null;proof=null;content=null;version=null;source=null;until=0;boot=-1;
    sequence++;playing=false;handler.removeCallbacks(expiry);
    if(wake!=null&&wake.isHeld())wake.release();
    if(had&&stop!=null)stop.run();
  }
  // Diagnostic observation MUST NOT call allowed(): that method enforces expiry.
  public static synchronized boolean[] diagnosticState(String authenticatedOwner) {
    boolean valid=uid!=null&&boot>=0&&boot==bootNow()&&SystemClock.elapsedRealtime()<until;
    return new boolean[]{valid,authenticatedOwner!=null&&authenticatedOwner.equals(uid)};
  }
  private static synchronized void schedule() {
    handler.removeCallbacks(expiry);
    if(uid!=null)handler.postDelayed(expiry,Math.max(1,Math.min(1000,until-SystemClock.elapsedRealtime())));
  }
}
