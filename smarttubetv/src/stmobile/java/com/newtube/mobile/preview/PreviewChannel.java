package com.newtube.mobile.preview;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Device-scoped, opt-in Salut preview channel. The bearer token never leaves the API origin. */
public final class PreviewChannel {
    private static final String API = "https://150.136.243.44/v1/previews";
    private static final String STATE_FILE = "salut-preview-state.json";
    private static final String JOB = "salut-preview-poll";
    private static final long THROTTLE_MS = TimeUnit.MINUTES.toMillis(15);
    private static volatile long sLastPoll;
    private static volatile Listing sLastListing;
    private static volatile HttpURLConnection sDownloadConnection;
    private static volatile boolean sDownloadCancelled;

    public static final class Build {
        public final String id, key, title, summary, head, sha256;
        public final int pr, versionCode;
        public final long expiresAt, createdAt;
        public final boolean stable;
        Build(String id, int pr, String key, String title, String summary, String head,
              String sha256, long expiresAt, long createdAt, int versionCode, boolean stable) {
            this.id=id; this.pr=pr; this.key=key; this.title=title; this.summary=summary;
            this.head=head; this.sha256=sha256; this.expiresAt=expiresAt; this.createdAt=createdAt;
            this.versionCode=versionCode; this.stable=stable;
        }
    }
    public static final class Listing {
        public final List<Build> builds; public final Build stable;
        Listing(List<Build> builds, Build stable) { this.builds=builds; this.stable=stable; }
    }
    public interface Callback { void done(@Nullable Listing listing, @Nullable Exception error); }
    private PreviewChannel() { }

    private static File stateFile(Context c) { return new File(c.getNoBackupFilesDir(), STATE_FILE); }
    private static JSONObject readState(Context c) {
        try (FileInputStream in=new FileInputStream(stateFile(c))) {
            ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] b=new byte[1024]; int n;
            while((n=in.read(b))!=-1) out.write(b,0,n);
            return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
        } catch(Exception ignored) { return new JSONObject(); }
    }
    private static synchronized void writeState(Context c,JSONObject state) {
        File target=stateFile(c), tmp=new File(target.getParentFile(),target.getName()+".part");
        try(FileOutputStream out=new FileOutputStream(tmp)) {
            out.write(state.toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync();
            if(!tmp.renameTo(target)) throw new IllegalStateException();
        } catch(Exception e) { tmp.delete(); throw new IllegalStateException("Preview state unavailable"); }
    }
    public static synchronized String token(Context c) {
        JSONObject s=readState(c); String token=s.optString("token","");
        if(token.matches("[0-9a-f]{64}")) return token;
        byte[] random=new byte[32]; new SecureRandom().nextBytes(random); token=hex(random);
        putState(s,"token",token);putState(s,"enrolled",false);putState(s,"authorized",false);writeState(c,s);return token;
    }
    public static String fingerprint(Context c) {
        return fingerprintForToken(token(c));
    }
    static String fingerprintForToken(String token) {
        if(token==null||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid device token");
        try { return hex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))).substring(0,32); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }
    public static boolean isEnrolled(Context c) { return readState(c).optBoolean("enrolled",false); }
    public static boolean isAuthorized(Context c) { return readState(c).optBoolean("authorized",false); }
    public static void enroll(Context c) {
        token(c);JSONObject s=readState(c);putState(s,"enrolled",true);putState(s,"authorized",false);writeState(c,s);
        schedule(c);
    }
    public static void unlink(Context c) { WorkManager.getInstance(c).cancelUniqueWork(JOB);cancelDownload();deletePrivateApks(c);PreviewNotifications.clear(c);stateFile(c).delete(); }
    public static void schedule(Context c) {
        if(!isEnrolled(c)) return;
        cleanPartials(c);
        PeriodicWorkRequest request=new PeriodicWorkRequest.Builder(PreviewPollWorker.class,6,TimeUnit.HOURS)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(JOB,ExistingPeriodicWorkPolicy.KEEP,request);
    }
    public static void check(Context c,@Nullable Callback callback,boolean force) {
        if(!isEnrolled(c)) { if(callback!=null)callback.done(null,new IllegalStateException("Not enrolled")); return; }
        long now=SystemClock.elapsedRealtime(); synchronized(PreviewChannel.class) {
            if(!force&&now-sLastPoll<THROTTLE_MS) { if(callback!=null)callback.done(sLastListing,null); return; } sLastPoll=now;
        }
        Context app=c.getApplicationContext(); new Thread(() -> {
            try { Listing list=fetchListing(app);JSONObject s=readState(app);putState(s,"authorized",true);writeState(app,s);if(callback!=null)callback.done(list,null); }
            catch(Revoked e) { revoke(app);if(callback!=null)callback.done(null,e); }
            catch(Exception e) { if(callback!=null)callback.done(null,e); }
        },"salut-preview-poll").start();
    }
    private static final class Revoked extends Exception { }

    public static Listing fetchListing(Context c)throws Exception {
        HttpURLConnection conn=apiConnection(API,token(c));
        try {
            int status=conn.getResponseCode();
            if(status==401||status==403){revoke(c);throw new Revoked();}
            if(status!=200)throw new java.io.IOException("Preview service returned "+status);
            JSONObject root=new JSONObject(readText(conn.getInputStream()));JSONArray array=root.getJSONArray("builds");List<Build> builds=new ArrayList<>();
            for(int i=0;i<array.length();i++){Build b=parse(array.getJSONObject(i));if(b.expiresAt>=System.currentTimeMillis())builds.add(b);}
            Build stable=root.isNull("stable")?null:parseStable(root.getJSONObject("stable"));
            cleanPartials(c);
            prunePrivateApks(c, builds, stable);
            installedSha256(c);
            sLastListing=new Listing(Collections.unmodifiableList(builds),stable);
            return sLastListing;
        } finally { conn.disconnect(); }
    }
    private static Build parse(JSONObject o)throws Exception {
        String id=o.getString("id"),hash=o.getString("sha256"),head=o.getString("head");
        if(!validBuildId(id)||!validSha256(hash)||!validHead(head))throw new java.io.IOException("Invalid preview metadata");
        return new Build(id,o.getInt("pr"),o.getString("key"),o.getString("title"),o.getString("summary"),head,hash,o.getLong("expiresAt"),o.getLong("createdAt"),o.getInt("versionCode"),false);
    }
    private static Build parseStable(JSONObject o)throws Exception {
        String hash=o.getString("sha256");if(!"stable".equals(o.getString("id"))||!validSha256(hash))throw new java.io.IOException("Invalid stable metadata");
        return new Build("stable",0,"",o.getString("title"),"","",hash,Long.MAX_VALUE,0,o.getInt("versionCode"),true);
    }

    public static File download(Context c,Build build)throws Exception {
        sDownloadCancelled=false;
        if(build.expiresAt<System.currentTimeMillis())throw new java.io.IOException("Build expired");
        HttpURLConnection meta=apiConnection(API+"/"+build.id,token(c));String target;
        try { int status=meta.getResponseCode();if(status==401||status==403){revoke(c);throw new Revoked();}if(status==404||status==410){File cached=cachedApk(c,build.sha256);if(cached!=null)cached.delete();throw new java.io.IOException("Build expired or withdrawn");}if(status!=200)throw new java.io.IOException("Download link unavailable");
            JSONObject j=new JSONObject(readText(meta.getInputStream()));if(!build.sha256.equals(j.getString("sha256"))||j.getLong("expiresAt")<System.currentTimeMillis())throw new java.io.IOException("Download metadata changed");target=j.getString("url");
        } finally { meta.disconnect(); }
        URL url=new URL(target);if(!allowed(url))throw new java.io.IOException("Unapproved download host");
        File dir=new File(c.getCacheDir(),"private-previews");if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Cache unavailable");cleanPartials(c);
        File partial=new File(dir,build.sha256+".part"),apk=new File(dir,build.sha256+".apk");
        try {
            boolean downloaded=false;
            for(int redirects=0;redirects<=5;redirects++) {
                if(sDownloadCancelled)throw new java.io.IOException("Download cancelled");
                HttpURLConnection d=(HttpURLConnection)url.openConnection();sDownloadConnection=d;d.setInstanceFollowRedirects(false);d.setConnectTimeout(15000);d.setReadTimeout(30000);int status=d.getResponseCode();
                if(status>=300&&status<400){String location=d.getHeaderField("Location");d.disconnect();if(location==null)throw new java.io.IOException("Invalid redirect");url=new URL(url,location);if(!allowed(url))throw new java.io.IOException("Unapproved redirect");continue;}
                if(status!=200)throw new java.io.IOException("APK download failed");
                try(InputStream in=d.getInputStream();FileOutputStream out=new FileOutputStream(partial)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(sDownloadCancelled)throw new java.io.IOException("Download cancelled");out.write(b,0,n);}out.getFD().sync();}finally{d.disconnect();sDownloadConnection=null;}downloaded=true;break;
            }
            if(!downloaded||!build.sha256.equals(sha256(partial)))throw new java.io.IOException("APK checksum mismatch");verifyPackage(c,partial,build);
            if(!partial.renameTo(apk))throw new java.io.IOException("APK cache replace failed");deleteOtherApks(c,apk);return apk;
        }catch(Exception e){partial.delete();apk.delete();throw e;}finally{sDownloadConnection=null;}
    }
    public static void cancelDownload(){sDownloadCancelled=true;HttpURLConnection c=sDownloadConnection;if(c!=null)c.disconnect();}
    static boolean allowed(URL url){return allowedDownloadUrl(url.getProtocol(),url.getHost())&&url.getUserInfo()==null&&(url.getPort()==-1||url.getPort()==443);}
    private static void verifyPackage(Context c,File apk,Build b)throws Exception {
        PackageManager pm=c.getPackageManager();PackageInfo p;
        if(Build.VERSION.SDK_INT>=33)p=pm.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));else p=pm.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
        if(p==null||!c.getPackageName().equals(p.packageName))throw new java.io.IOException("Unexpected package");
        long code=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;if(code!=b.versionCode)throw new java.io.IOException("Unexpected version");
        PackageInfo installed=Build.VERSION.SDK_INT>=33?pm.getPackageInfo(c.getPackageName(),PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES)):pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        android.content.pm.Signature[] a=Build.VERSION.SDK_INT>=28?p.signingInfo.getApkContentsSigners():p.signatures;
        android.content.pm.Signature[] current=Build.VERSION.SDK_INT>=28?installed.signingInfo.getApkContentsSigners():installed.signatures;
        if(a==null||current==null||a.length==0||current.length==0||a.length!=current.length)throw new java.io.IOException("Signing identity mismatch");
        java.util.Arrays.sort(a,java.util.Comparator.comparing(android.content.pm.Signature::toCharsString));java.util.Arrays.sort(current,java.util.Comparator.comparing(android.content.pm.Signature::toCharsString));for(int i=0;i<a.length;i++)if(!a[i].equals(current[i]))throw new java.io.IOException("Signing identity mismatch");
        long installedCode=Build.VERSION.SDK_INT>=28?installed.getLongVersionCode():installed.versionCode;if(code<installedCode)throw new java.io.IOException("Downgrade refused");
    }
    public static File cachedApk(Context c,String hash){File f=new File(new File(c.getCacheDir(),"private-previews"),hash+".apk");return f.isFile()?f:null;}
    static boolean validBuildId(String id){return id!=null&&id.matches("[0-9]+");}
    static boolean validSha256(String hash){return hash!=null&&hash.matches("[0-9a-f]{64}");}
    static boolean validHead(String head){return head!=null&&head.matches("[0-9a-f]{40}");}
    static boolean allowedDownloadUrl(String scheme,String host){if(scheme==null||host==null||!"https".equalsIgnoreCase(scheme))return false;String h=host.toLowerCase(java.util.Locale.ROOT);return h.equals("github.com")||(h.endsWith(".githubusercontent.com")&&!h.equals("githubusercontent.com"))||(h.endsWith(".blob.core.windows.net")&&!h.equals("blob.core.windows.net"));}
    private static void prunePrivateApks(Context c,List<Build> builds,Build stable){java.util.Set<String> keep=new java.util.HashSet<>();long now=System.currentTimeMillis();for(Build b:builds)if(b.expiresAt>=now)keep.add(b.sha256);if(stable!=null)keep.add(stable.sha256);File dir=new File(c.getCacheDir(),"private-previews");File[] files=dir.listFiles();if(files!=null)for(File f:files)if(f.getName().endsWith(".apk")&&!keep.contains(f.getName().substring(0,f.getName().length()-4)))f.delete();}
    private static void cleanPartials(Context c){File dir=new File(c.getCacheDir(),"private-previews");File[] files=dir.listFiles();if(files!=null)for(File f:files)if(f.getName().endsWith(".part"))f.delete();}
    private static void deleteOtherApks(Context c,File keep){File dir=new File(c.getCacheDir(),"private-previews");File[] files=dir.listFiles();if(files!=null)for(File f:files)if(f.getName().endsWith(".apk")&&!f.equals(keep))f.delete();}
    /** Hash of installed APK, cached against PackageInfo.lastUpdateTime so builds aren't inferred from version alone. */
    public static String installedSha256(Context c){try{PackageInfo p=Build.VERSION.SDK_INT>=33?c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.PackageInfoFlags.of(0)):c.getPackageManager().getPackageInfo(c.getPackageName(),0);JSONObject s=readState(c);long stamp=p.lastUpdateTime;if(s.optLong("installedStamp",-1)==stamp&&validSha256(s.optString("installedSha","")))return s.optString("installedSha");String hash=sha256(new File(p.applicationInfo.sourceDir));putState(s,"installedStamp",stamp);putState(s,"installedSha",hash);writeState(c,s);return hash;}catch(Exception e){return "";}}
    public static boolean isInstalled(Context c,Build b){return b.sha256.equals(installedSha256(c));}
    public static void deletePrivateApks(Context c){File d=new File(c.getCacheDir(),"private-previews");File[] files=d.listFiles();if(files!=null)for(File f:files)f.delete();if(d.exists())d.delete();}
    private static void revoke(Context c){WorkManager.getInstance(c).cancelUniqueWork(JOB);cancelDownload();deletePrivateApks(c);PreviewNotifications.clear(c);sLastListing=null;JSONObject s=readState(c);putState(s,"authorized",false);putState(s,"enrolled",false);writeState(c,s);}
    private static void putState(JSONObject state,String key,Object value){try{state.put(key,value);}catch(Exception e){throw new IllegalStateException("Preview state unavailable");}}
    private static HttpURLConnection apiConnection(String address,String bearer)throws Exception{URL url=new URL(address);if(!"https".equals(url.getProtocol())||!"150.136.243.44".equals(url.getHost()))throw new java.io.IOException("Invalid API origin");HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setRequestProperty("Authorization","Bearer "+bearer);c.setRequestProperty("Accept","application/json");return c;}
    private static String readText(InputStream in)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new java.io.IOException("Response too large");out.write(b,0,n);}return new String(out.toByteArray(),StandardCharsets.UTF_8);}
    private static String sha256(File file)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}return hex(d.digest());}
    private static String hex(byte[] b){StringBuilder s=new StringBuilder(b.length*2);for(byte x:b)s.append(String.format(java.util.Locale.ROOT,"%02x",x&255));return s.toString();}
}
