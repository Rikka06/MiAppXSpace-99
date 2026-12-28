// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.os.*;
import android.content.pm.ApplicationInfo;
import java.io.*;
import java.nio.channels.FileLock;
import java.util.*;
import java.util.concurrent.*;


/** Runs with system identity. Mutations are restricted to the original SecurityCore process. */
final class ProfileBackend {
    static volatile Object ums,pm,am;
    interface PackageDeleter { void delete(String pkg,int id)throws Exception; }
    static boolean cleanupOp(String op){return "reset-plan".equals(op)||"reset".equals(op)||"prune".equals(op)||"remove".equals(op)||"restart-launcher".equals(op);}
    static boolean queryOp(String op){return "instances".equals(op)||"stock-instance".equals(op)||"module-instances".equals(op)||"reset-plan".equals(op)||"notify-label".equals(op);}
    static void requireOperationReady(String op){
        if("spaces".equals(op)||"labels".equals(op))return;
        if(cleanupOp(op)||queryOp(op)){
            if("starting".equals(RuntimeHealth.snapshot().getProperty("state")))throw new IllegalStateException("System Hook is starting");
            return;
        }
        RuntimeHealth.requireReady();
    }
    static Object service(String name,String type)throws Exception{
        IBinder b=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,name);
        return Class.forName(type+"$Stub").getMethod("asInterface",IBinder.class).invoke(null,b);
    }
    static Object user(int id)throws Exception{return Reflect.call(ums,"getUserInfo",id);}
    static Object field(Object o,String name)throws Exception{return o.getClass().getField(name).get(o);}
    static boolean installed(String pkg,int id)throws Exception{
        ApplicationInfo app=(ApplicationInfo)Reflect.call(pm,"getApplicationInfo",pkg,0L,id);
        return app!=null&&(app.flags&ApplicationInfo.FLAG_INSTALLED)!=0;
    }
    static void verify(int id,Properties p)throws Exception{
        Object u=user(id);
        if(u==null||!CloneRegistry.TYPE.equals(field(u,"userType"))||!Integer.valueOf(0).equals(field(u,"profileGroupId"))||(((Integer)field(u,"flags"))&CloneRegistry.FLAG)==0||Boolean.TRUE.equals(field(u,"partial")))throw new SecurityException("Invalid XSpace CLONE "+id);
        if(id!=999&&!field(u,"serialNumber").toString().equals(p.getProperty("space."+id)))throw new SecurityException("Unowned XSpace profile "+id);
    }
    static int[] spaces(Properties p)throws Exception{
        ArrayList<Integer> list=new ArrayList<>();
        for(int id=CloneRegistry.MAX;id>=CloneRegistry.MIN;id--)if(CloneRegistry.extra(id,p))try{verify(id,p);list.add(id);}catch(Exception ignored){}
        int[] result=new int[list.size()];for(int i=0;i<result.length;i++)result[i]=list.get(i);return result;
    }
    static boolean stockInstalled(String pkg)throws Exception{
        return user(CloneSlots.STOCK)!=null&&installed(pkg,CloneSlots.STOCK);
    }
    static int[] moduleInstances(String pkg,Properties p)throws Exception{
        ArrayList<Integer> list=new ArrayList<>();
        for(int id:spaces(p))if(installed(pkg,id))list.add(id);
        int[] result=new int[list.size()];for(int i=0;i<result.length;i++)result[i]=list.get(i);return result;
    }
    static int[] instances(String pkg,Properties p)throws Exception{
        ArrayList<Integer> list=new ArrayList<>();
        if(user(0)!=null&&installed(pkg,0))list.add(0);
        if(stockInstalled(pkg))list.add(CloneSlots.STOCK);
        for(int id:moduleInstances(pkg,p))list.add(id);
        int[] result=new int[list.size()];for(int i=0;i<result.length;i++)result[i]=list.get(i);return result;
    }
    static void boot(int id)throws Exception{
        ProfileStartup.boot(am,ums,id);
    }
    static boolean trusted(int uid,int pid){
        if(uid==0)return true;
        if(uid!=1000)return false;
        try(FileInputStream in=new FileInputStream("/proc/"+pid+"/cmdline")){
            byte[] bytes=new byte[256];int n=in.read(bytes);int end=0;while(end<n&&bytes[end]!=0)end++;
            String process=new String(bytes,0,end,"UTF-8");
            return process.equals("com.miui.securitycore")||process.equals("com.miui.securitycore.remote")||process.startsWith("com.miui.securitycore:");
        }catch(IOException e){return false;}
    }
    static boolean settings(int uid,int pid){
        if(uid!=1000)return false;
        try(FileInputStream in=new FileInputStream("/proc/"+pid+"/cmdline")){
            byte[] bytes=new byte[256];int n=in.read(bytes),end=0;while(end<n&&bytes[end]!=0)end++;
            return "com.android.settings".equals(new String(bytes,0,end,"UTF-8"));
        }catch(IOException e){return false;}
    }
    static void readLabels(String pkg,Properties p,Bundle out){
        if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Invalid package");
        Map<Integer,String> map=CloneSlots.labelsForPackage(p,pkg);
        int[] ids=new int[map.size()];String[] names=new String[map.size()];
        int i=0;for(Map.Entry<Integer,String> e:map.entrySet()){ids[i]=e.getKey();names[i]=e.getValue();i++;}
        out.putIntArray("ids",ids);out.putStringArray("names",names);
    }
    static void withRegistryLock(ProfileReset.RegistryUpdate update)throws Exception{
        synchronized(ProfileBackend.class){
            Registry.DIR.mkdirs();
            try(FileOutputStream out=new FileOutputStream(new File(Registry.DIR,"profile-control.lock"),true);FileLock lock=out.getChannel().lock()){
                update.apply(CloneRegistry.read());
            }
        }
    }
    static void writeRegistry(Properties p)throws Exception{
        CloneRegistry.write(p);
        LauncherTitles.writeRegistryCustomLabels(p);
    }
    static String fileStamp(File file){
        try{
            android.system.StructStat st=android.system.Os.stat(file.getPath());
            return st.st_mtime+":"+st.st_ino+":"+st.st_size;
        }catch(Throwable ignored){return "";}
    }
    private static String readTrimmed(File file){
        if(!file.isFile())return "";
        try(FileInputStream in=new FileInputStream(file)){
            byte[] buf=new byte[128];int n=in.read(buf);
            return n<=0?"":new String(buf,0,n,java.nio.charset.StandardCharsets.UTF_8).trim();
        }catch(IOException ignored){return "";}
    }
    static boolean waitForCustomLabelsSync(String expectedStamp,long timeoutMs){
        if(expectedStamp==null||expectedStamp.isEmpty())return false;
        long deadline=SystemClock.elapsedRealtime()+timeoutMs;
        while(true){
            String synced=readTrimmed(LauncherTitles.TITLES_SYNCED);
            if(!synced.isEmpty()){
                if(synced.equals(expectedStamp))return true;
                String current=fileStamp(LauncherTitles.REGISTRY_CUSTOM_LABELS);
                if(!current.isEmpty()&&synced.equals(current))return true;
            }
            long left=deadline-SystemClock.elapsedRealtime();
            if(left<=0)return false;
            SystemClock.sleep(Math.min(25L,left));
        }
    }
    static void restartLauncher()throws Exception{
        String stamp=fileStamp(LauncherTitles.REGISTRY_CUSTOM_LABELS);
        if(!stamp.isEmpty())waitForCustomLabelsSync(stamp,2000L);
        DisplayHooks.invalidateLabels();
        Reflect.call(am,"forceStopPackage","com.miui.home",0);
    }
    static void rename(String pkg,int id,String rawLabel,Properties p,Bundle out)throws Exception{
        if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Invalid package");
        if(id!=CloneSlots.STOCK&&(id<CloneRegistry.MIN||id>CloneRegistry.MAX))throw new SecurityException("Invalid clone target");
        verify(id,p);
        if(!installed(pkg,id))throw new IllegalStateException("Instance missing");
        String clean=CloneSlots.validateLabel(rawLabel);
        CloneSlots.setLabel(p,id,pkg,clean);writeRegistry(p);
        DisplayHooks.invalidateLabels();
        out.putInt("user",id);out.putString("label",clean);
    }
    static final java.util.concurrent.ExecutorService RECLAIM_EXECUTOR=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"miapp-space-reclaim");t.setDaemon(true);return t;
    });
    static void install(ClassLoader loader)throws Exception{
        Class<?> stub=HookReflect.findClass("android.os.IUserManager$Stub",loader);
        if(Hooks.hookAllMethods(stub,"onTransact",new HookCallback(){
            @Override protected void beforeHookedMethod(Param hook)throws Throwable{
                if(Integer.valueOf(0x00584302).equals(hook.args[0])){
                    Parcel in=(Parcel)hook.args[1],reply=(Parcel)hook.args[2];
                    try{
                        in.enforceInterface("android.os.IUserManager");int id=in.readInt();in.enforceNoDataAvail();
                        long token=Binder.clearCallingIdentity();boolean owned=false;
                        try{ums=hook.thisObject;Properties p=CloneRegistry.read();if(CloneRegistry.extra(id,p)){verify(id,p);owned=true;}}finally{Binder.restoreCallingIdentity(token);}
                        reply.writeNoException();reply.writeInt(owned?1:0);
                    }catch(Throwable e){reply.writeException(new SecurityException(e.toString()));}
                    hook.setResult(true);return;
                }
                if(!Integer.valueOf(ProfileRpc.TRANSACTION).equals(hook.args[0]))return;
                Parcel data=(Parcel)hook.args[1],reply=(Parcel)hook.args[2];
                Bundle result=new Bundle();long identity=0;boolean cleared=false;
                try{
                    data.enforceInterface(ProfileRpc.TOKEN);
                    String op=data.readString(),pkg=data.readString();int id=data.readInt();
                    String label="rename".equals(op)?data.readString():null;
                    data.enforceNoDataAvail();
                    boolean readonly="spaces".equals(op)||"labels".equals(op);
                    boolean notificationPolicy=NotificationPolicyAccess.operation(op);
                    if(notificationPolicy){
                        if(!settings(Binder.getCallingUid(),Binder.getCallingPid()))throw new SecurityException("Only owner Settings may manage clone notification policy");
                    }else if(!readonly&&!trusted(Binder.getCallingUid(),Binder.getCallingPid()))throw new SecurityException("Only owner SecurityCore may manage XSpace");
                    if(!readonly)requireOperationReady(op);
                    ums=hook.thisObject;
                    identity=Binder.clearCallingIdentity();cleared=true;
                    if(pm==null)pm=service("package","android.content.pm.IPackageManager");
                    if(am==null)am=service("activity","android.app.IActivityManager");
                    if("labels".equals(op)){
                        readLabels(pkg,CloneRegistry.read(),result);
                    }else if(readonly){
                        result.putIntArray("ids",spaces(CloneRegistry.read()));
                        result.putString("version",BuildConfig.VERSION_NAME);
                    }else if(queryOp(op)){
                        execute(op,pkg,id,CloneRegistry.read(),result);
                    }else if("restart-launcher".equals(op)){
                        restartLauncher();
                        result.putBoolean("restarted",true);
                    }else if("prune".equals(op)){
                        // Never hold the registry lock across slow removeUser polling so concurrent renames stay instant.
                        ProfileReset.PruneResult pruned=ProfileReset.pruneEmpty(ums,pm,240,250,SystemClock::sleep,ProfileBackend::withRegistryLock,ProfileBackend::writeRegistry);
                        DisplayHooks.invalidateLabels();
                        result.putInt("removedSpaces",pruned.removedSpaces);result.putInt("prunedKeys",pruned.prunedKeys);
                    }else if(notificationPolicy){
                        synchronized(ProfileBackend.class){
                            if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Invalid package");
                            verify(id,CloneRegistry.read());
                            if(!installed(pkg,id))throw new IllegalArgumentException("Missing clone application");
                            NotificationPolicyAccess.execute(op,pkg,id,result);
                        }
                    }else{
                        boolean[] reclaimRemoved={false};
                        withRegistryLock(p->{
                            if("rename".equals(op))rename(pkg,id,label,p,result);
                            else if("remove".equals(op)&&id>=CloneRegistry.MIN&&id<=CloneRegistry.MAX){
                                if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Invalid package");
                                verify(id,p);
                                removeModuleApp(pm,pkg,id,p,ProfileBackend::writeRegistry,ProfileBackend::deleteInstalledPackage);
                                DisplayHooks.invalidateLabels();
                                result.putIntArray("ids",instances(pkg,p));
                                reclaimRemoved[0]=true;
                            }else execute(op,pkg,id,p,result);
                        });
                        if(reclaimRemoved[0]){
                            if(ProfileReset.reclaimIfEmpty(ums,pm,id,240,250,SystemClock::sleep,ProfileBackend::withRegistryLock,ProfileBackend::writeRegistry))
                                DisplayHooks.invalidateLabels();
                        }
                    }
                }catch(Throwable e){
                    Throwable cause=e;while(cause.getCause()!=null)cause=cause.getCause();
                    result.putString("error",cause.toString());android.util.Log.e(ProfileHook.TAG,"System RPC refused/failed",e);
                }finally{if(cleared)Binder.restoreCallingIdentity(identity);}
                reply.writeNoException();reply.writeBundle(result);hook.setResult(true);
            }
        }).isEmpty())throw new IllegalStateException("XSpace system endpoint missing");
        // Monitor permanent single-user package removals to reclaim now-empty 900..998 spaces.
        Class<?> removedListener=HookReflect.findClass("com.android.server.pm.LauncherAppsService$LauncherAppsImpl$PackageRemovedListener",loader);
        if(Hooks.hookAllMethods(removedListener,"onReceive",new HookCallback(){
            @Override protected void afterHookedMethod(Param hook){
                if(hook.hasThrowable()||hook.args.length<2||!(hook.args[1] instanceof android.content.Intent))return;
                android.content.Intent intent=(android.content.Intent)hook.args[1];
                if(!"android.intent.action.PACKAGE_REMOVED_INTERNAL".equals(intent.getAction()))return;
                if(intent.getBooleanExtra("android.intent.extra.REPLACING",false))return;
                int userId=intent.getIntExtra("android.intent.extra.user_handle",Integer.MIN_VALUE);
                if(userId<CloneRegistry.MIN||userId>CloneRegistry.MAX)return;
                android.net.Uri data=intent.getData();
                String pkg=data==null?null:data.getSchemeSpecificPart();
                if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())return;
                scheduleExternalUninstallReclaim(userId,pkg);
            }
        }).isEmpty())throw new IllegalStateException("XSpace package removal listener missing");
    }
    private static void scheduleExternalUninstallReclaim(int id,String pkg){
        RECLAIM_EXECUTOR.execute(()->{
            long identity=Binder.clearCallingIdentity();
            try{
                if(ums==null)ums=service("user","android.os.IUserManager");
                if(pm==null)pm=service("package","android.content.pm.IPackageManager");
                if(ums==null||pm==null)return;
                reclaimAfterExternalUninstall(ums,pm,id,pkg,240,250,SystemClock::sleep,ProfileBackend::withRegistryLock,ProfileBackend::writeRegistry);
            }catch(Throwable e){
                android.util.Log.w(ProfileHook.TAG,"Auto-reclaim after uninstall failed for "+pkg+" u"+id,e);
            }finally{Binder.restoreCallingIdentity(identity);}
        });
    }
    static boolean reclaimAfterExternalUninstall(Object users,Object pkgManager,int id,String pkg,Properties p,int maxWaitAttempts,long sleepMs,ProfileReset.Writer writer,ProfileReset.Sleeper sleeper)throws Exception{
        return reclaimAfterExternalUninstall(users,pkgManager,id,pkg,maxWaitAttempts,sleepMs,sleeper,update->update.apply(p),writer);
    }
    static boolean reclaimAfterExternalUninstall(Object users,Object pkgManager,int id,String pkg,int maxWaitAttempts,long sleepMs,ProfileReset.Sleeper sleeper,ProfileReset.RegistryGate gate,ProfileReset.Writer writer)throws Exception{
        if(id<CloneRegistry.MIN||id>CloneRegistry.MAX||pkg==null||!Registry.PACKAGE.matcher(pkg).matches())return false;
        boolean[] proceed={false},changed={false};
        gate.run(p->{
            if(!CloneRegistry.extra(id,p)||p.containsKey("pending."+id))return;
            try{ProfileReset.verifyRemovable(users,id,p,true);}
            catch(IllegalStateException unowned){return;}
            // Confirm the package is actually uninstalled (guards against concurrent re-install).
            Object target=Reflect.call(pkgManager,"getApplicationInfo",pkg,0L,id);
            int flags=target==null?0:target instanceof ApplicationInfo?((ApplicationInfo)target).flags:(Integer)field(target,"flags");
            if(target!=null&&(flags&ApplicationInfo.FLAG_INSTALLED)!=0)return;
            if(p.remove("app."+id+"."+pkg)!=null)changed[0]=true;
            if(p.remove("label."+id+"."+pkg)!=null)changed[0]=true;
            if(changed[0])writer.write(p);
            proceed[0]=true;
        });
        if(!proceed[0])return false;
        boolean reclaimed=ProfileReset.reclaimIfEmpty(users,pkgManager,id,maxWaitAttempts,sleepMs,sleeper,gate,writer);
        if(changed[0]||reclaimed)DisplayHooks.invalidateLabels();
        return reclaimed;
    }
    static void execute(String op,String pkg,int id,Properties p,Bundle out)throws Exception{
        if("reset-plan".equals(op)){
            ProfileReset.Plan plan=ProfileReset.plan(ums,p);
            ProfileReset.PrunePlan prune=ProfileReset.prunePlan(ums,pm,p);
            out.putIntArray("ids",plan.ids);out.putBoolean("stale",plan.hasStale);
            out.putInt("emptyCount",prune.emptySpaces.length);out.putInt("staleKeyCount",prune.staleKeys.size());
            return;
        }
        if("prune".equals(op)){
            ProfileReset.PruneResult pruned=ProfileReset.pruneEmpty(ums,pm,p,240,250,ProfileBackend::writeRegistry,SystemClock::sleep);
            DisplayHooks.invalidateLabels();
            out.putInt("removedSpaces",pruned.removedSpaces);out.putInt("prunedKeys",pruned.prunedKeys);
            return;
        }
        if("reset".equals(op)){ProfileReset.remove(ums,p,240,250,ProfileBackend::writeRegistry,SystemClock::sleep);DisplayHooks.invalidateLabels();out.putBoolean("complete",true);return;}
        if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Invalid package");
        if("notify-label".equals(op)){DisplayHooks.invalidateLabels();DisplayHooks.notifyPackageChanged(id,pkg);out.putBoolean("notified",true);return;}
        if("instances".equals(op)){out.putIntArray("ids",instances(pkg,p));return;}
        if("stock-instance".equals(op)){out.putBoolean("installed",stockInstalled(pkg));return;}
        if("module-instances".equals(op)){out.putIntArray("ids",moduleInstances(pkg,p));return;}
        if("add".equals(op)){
            if(!installed(pkg,0))throw new IllegalStateException("Original application missing");
            ApplicationInfo original=(ApplicationInfo)Reflect.call(pm,"getApplicationInfo",pkg,0L,0);
            if((original.flags&ApplicationInfo.FLAG_SYSTEM)!=0)throw new SecurityException("System applications cannot be cloned here");
            if(id==CloneSlots.STOCK||!CloneSlots.allowed(id))throw new IllegalArgumentException("应用分身只能创建模块槽位 998.."+CloneSlots.MIN_ACTIVE+"（系统分身 999 请使用顶部开关）。");
            CloneSlots.requireCreate(moduleInstances(pkg,p),id);
            android.util.SparseBooleanArray removing=(android.util.SparseBooleanArray)HookReflect.getObjectField(ums,"mRemovingUserIds");
            if(removing.get(id))throw new IllegalStateException("这个分身空间刚被删除，需要重启后才能重新创建。");
            if(user(id)!=null){
                verify(id,p);
                if(installed(pkg,id))throw new IllegalStateException("应用"+(1001-id)+"（空间 "+id+"）已存在，未自动顺延。");
            }
            if(user(id)==null){
                String token=UUID.randomUUID().toString();p.setProperty("space."+id,"pending:"+token);p.setProperty("pending."+id,token);CloneRegistry.write(p);
                try{
                    Object u=Reflect.call(ums,"createProfileForUserWithThrow",CloneRegistry.name(id),CloneRegistry.TYPE,0,0,null);
                    if(!Integer.valueOf(id).equals(field(u,"id")))throw new IllegalStateException("Unexpected created profile ID");
                    p.setProperty("space."+id,field(u,"serialNumber").toString());p.remove("pending."+id);CloneRegistry.write(p);
                }catch(Exception e){if(user(id)==null){p.remove("space."+id);p.remove("pending."+id);CloneRegistry.write(p);}throw e;}
            }
            verify(id,p);boot(id);
            if(!Integer.valueOf(1).equals(Reflect.call(pm,"installExistingPackageAsUser",pkg,id,4210688,4,null))||!installed(pkg,id))throw new IllegalStateException("Native package install failed");
            p.setProperty("app."+id+"."+pkg,field(user(id),"serialNumber").toString());
            CloneSlots.removeLabel(p,id,pkg);writeRegistry(p);DisplayHooks.invalidateLabels();
            out.putInt("user",id);out.putIntArray("ids",moduleInstances(pkg,p));return;
        }
        if(id==999){
            verify(id,p);
            if("start".equals(op)){if(!installed(pkg,id))throw new IllegalStateException("Instance missing");boot(id);out.putInt("user",id);return;}
            if("remove".equals(op)){
                if(p.remove("label.999."+pkg)!=null){writeRegistry(p);DisplayHooks.invalidateLabels();}
                out.putBoolean("stock",true);out.putInt("user",999);return;
            }
        }
        if(id<CloneRegistry.MIN||id>CloneRegistry.MAX)throw new SecurityException("Invalid clone target");
        verify(id,p);
        if("start".equals(op)){if(!installed(pkg,id))throw new IllegalStateException("Instance missing");boot(id);out.putInt("user",id);return;}
        if("remove".equals(op)){
            removeModuleApp(pm,pkg,id,p,ProfileBackend::writeRegistry,ProfileBackend::deleteInstalledPackage);
            ProfileReset.reclaimIfEmpty(ums,pm,id,p,240,250,ProfileBackend::writeRegistry,SystemClock::sleep);
            DisplayHooks.invalidateLabels();
            out.putIntArray("ids",instances(pkg,p));return;
        }
        throw new IllegalArgumentException("Unknown operation "+op);
    }
    static void removeModuleApp(Object pkgManager,String pkg,int id,Properties p,ProfileReset.Writer writer,PackageDeleter deleter)throws Exception{
        String key="app."+id+"."+pkg,labelKey="label."+id+"."+pkg;
        Object target=Reflect.call(pkgManager,"getApplicationInfo",pkg,0L,id);
        int flags=target==null?0:target instanceof ApplicationInfo?((ApplicationInfo)target).flags:(Integer)field(target,"flags");
        if(target!=null&&(flags&ApplicationInfo.FLAG_INSTALLED)!=0){
            if((flags&ApplicationInfo.FLAG_SYSTEM)!=0)throw new SecurityException("System applications cannot be removed here");
            deleter.delete(pkg,id);
        }
        boolean changed=p.remove(key)!=null;
        if(p.remove(labelKey)!=null)changed=true;
        if(changed)writer.write(p);
    }
    static void deleteInstalledPackage(String pkg,int id)throws Exception{
        CountDownLatch done=new CountDownLatch(1);int[] status={Integer.MIN_VALUE};
        Binder callback=new Binder(){
            @Override protected boolean onTransact(int code,Parcel in,Parcel reply,int flags){
                if(code==1){in.enforceInterface("android.content.pm.IPackageDeleteObserver");in.readString();status[0]=in.readInt();done.countDown();if(reply!=null)reply.writeNoException();return true;}return false;
            }
        };
        Object observer=Class.forName("android.content.pm.IPackageDeleteObserver$Stub").getMethod("asInterface",IBinder.class).invoke(null,callback);
        Reflect.call(pm,"deletePackageAsUser",pkg,-1,observer,id,0);
        boolean completed=done.await(25,TimeUnit.SECONDS);
        if(installed(pkg,id))throw new IllegalStateException("Instance removal failed "+(completed?status[0]:"timeout"));
    }
}
