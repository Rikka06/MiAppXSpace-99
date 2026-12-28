// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.app.ActivityManager;
import android.content.*;
import android.content.pm.*;
import android.os.Binder;
import java.util.*;


/** Labels only copies returned to launcher/UI callers; stored package identity is unchanged. */
final class DisplayHooks {
    static Context context;
    private static volatile Object launcherService;
    private static volatile Properties cachedLabels=new Properties();
    private static volatile long labelChecked;
    static void invalidateLabels(){labelChecked=0;}
    static void notifyPackageChanged(int id,String pkg){
        if(!isClone(id)||pkg==null||!Registry.PACKAGE.matcher(pkg).matches())return;
        try{
            Object svc=launcherService;
            if(svc==null)svc=Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"launcherapps");
            if(svc==null)return;
            android.os.Handler handler=(android.os.Handler)HookReflect.getObjectField(svc,"mCallbackHandler");
            Object target=svc;
            Runnable task=()->{
                try{
                    android.os.UserHandle user=android.os.UserHandle.getUserHandleForUid(id*100000);
                    android.os.RemoteCallbackList<?> listeners=(android.os.RemoteCallbackList<?>)HookReflect.getObjectField(target,"mListeners");
                    int n=listeners.beginBroadcast(),sent=0;
                    try{
                        for(int i=0;i<n;i++){
                            Object listener=listeners.getBroadcastItem(i);
                            Object cookie=listeners.getBroadcastCookie(i);
                            if(!Boolean.TRUE.equals(Reflect.call(target,"isEnabledProfileOf",cookie,user,"onPackageModified")))continue;
                            if(!Boolean.TRUE.equals(Reflect.call(target,"isPackageVisibleToListener",pkg,cookie,user)))continue;
                            try{Reflect.call(listener,"onPackageChanged",user,pkg);sent++;}
                            catch(Throwable e){android.util.Log.w(ProfileHook.TAG,"onPackageChanged callback failed for "+pkg+" u"+id,e);}
                        }
                    }finally{listeners.finishBroadcast();}
                    android.util.Log.i(ProfileHook.TAG,"notifyPackageChanged pkg="+pkg+" u="+id+" sent="+sent+"/"+n);
                }catch(Throwable e){android.util.Log.w(ProfileHook.TAG,"notifyPackageChanged dispatch failed for "+pkg+" u"+id,e);}
            };
            if(handler!=null)handler.post(task);else task.run();
        }catch(Throwable e){android.util.Log.w(ProfileHook.TAG,"notifyPackageChanged failed for "+pkg+" u"+id,e);}
    }
    static Properties labels(){
        long now=android.os.SystemClock.elapsedRealtime();
        if(labelChecked==0||now-labelChecked>500){
            try{cachedLabels=CloneRegistry.read();}
            catch(java.io.IOException e){android.util.Log.e(ProfileHook.TAG,"Label registry unavailable",e);}
            labelChecked=now;
        }
        return cachedLabels;
    }
    static String displayLabel(String pkg,int id)throws Exception{
        String custom=CloneSlots.customLabel(labels(),id,pkg);
        return custom!=null?custom:CloneSlots.label(baseLabel(pkg),id);
    }
    static boolean isClone(int id){return id==999||ProfileHook.extra(id);}
    static boolean uiCaller(){
        try{
            if(ProfileBackend.pm==null)ProfileBackend.pm=ProfileBackend.service("package","android.content.pm.IPackageManager");
            String[] names=(String[])Reflect.call(ProfileBackend.pm,"getPackagesForUid",Binder.getCallingUid());
            if(names!=null)for(String name:names)if(name.equals("com.miui.home")||name.equals("com.android.systemui")||name.equals("com.miui.securitycore")||name.equals("com.miui.securitycenter")||name.equals("com.android.settings"))return true;
        }catch(Exception ignored){}
        return false;
    }
    static CharSequence baseLabel(String pkg)throws Exception{
        if(ProfileBackend.pm==null)ProfileBackend.pm=ProfileBackend.service("package","android.content.pm.IPackageManager");
        ApplicationInfo owner=(ApplicationInfo)Reflect.call(ProfileBackend.pm,"getApplicationInfo",pkg,0L,0);
        if(owner==null)return pkg;
        if(context==null)context=(Context)HookReflect.callMethod(HookReflect.callStaticMethod(Class.forName("android.app.ActivityThread"),"currentActivityThread"),"getSystemContext");
        return owner.loadLabel(context.getPackageManager());
    }
    static ApplicationInfo app(ApplicationInfo original,int id)throws Exception{
        ApplicationInfo copy=new ApplicationInfo(original);copy.nonLocalizedLabel=displayLabel(copy.packageName,id);return copy;
    }
    static ActivityInfo activity(ActivityInfo original,int id)throws Exception{
        ActivityInfo copy=new ActivityInfo(original);copy.nonLocalizedLabel=displayLabel(copy.packageName,id);
        copy.applicationInfo=app(original.applicationInfo,id);return copy;
    }
    static void install(ClassLoader loader)throws Throwable{
        Class<?> users=HookReflect.findClass("com.android.server.pm.UserManagerService",loader);
        Hooks.hookAllMethods(users,"hasBadge",new HookCallback(){
            @Override protected void afterHookedMethod(Param m){if(!m.hasThrowable()&&isClone((Integer)m.args[0]))m.setResult(false);}
        });
        Class<?> packages=HookReflect.findClass("com.android.server.pm.PackageManagerService$IPackageManagerImpl",loader);
        for(String method:new String[]{"getApplicationInfo","getActivityInfo","getPackageInfo"})Hooks.hookAllMethods(Reflect.declaringClass(packages,method),method,new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.getResult()==null||!uiCaller())return;
                Object value=m.getResult();ApplicationInfo info=value instanceof ActivityInfo?((ActivityInfo)value).applicationInfo:value instanceof PackageInfo?((PackageInfo)value).applicationInfo:value instanceof ApplicationInfo?(ApplicationInfo)value:null;
                if(info==null||!isClone(info.uid/100000))return;
                int id=info.uid/100000;
                if(value instanceof PackageInfo){PackageInfo copy=ManagementHooks.copy((PackageInfo)value);copy.applicationInfo=app(info,id);m.setResult(copy);}
                else m.setResult(value instanceof ActivityInfo?activity((ActivityInfo)value,id):app(info,id));
            }
        });
        Class<?> launcher=HookReflect.findClass("com.android.server.pm.LauncherAppsService$LauncherAppsImpl",loader);
        HookCallback launcherLabels=new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                launcherService=m.thisObject;
                if(m.hasThrowable()||m.getResult()==null)return;
                Object result=m.getResult();List<?> list=(List<?>)Reflect.call(result,"getList");
                for(Object entry:list){
                    ActivityInfo info=(ActivityInfo)Reflect.call(entry,"getActivityInfo");int id=info.applicationInfo.uid/100000;
                    if(isClone(id))Reflect.field(entry,"mActivityInfo",activity(info,id));
                }
            }
        };
        Hooks.hookAllMethods(launcher,"getLauncherActivities",launcherLabels);
        Hooks.hookAllMethods(launcher,"resolveLauncherActivityInternal",new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                launcherService=m.thisObject;
                if(m.hasThrowable()||m.getResult()==null)return;
                Object entry=m.getResult();
                ActivityInfo info=(ActivityInfo)Reflect.call(entry,"getActivityInfo");
                if(info!=null&&info.applicationInfo!=null){
                    int id=info.applicationInfo.uid/100000;
                    if(isClone(id))Reflect.field(entry,"mActivityInfo",activity(info,id));
                }
            }
        });
        ShortcutRenameHooks.install(launcher);
        Class<?> tasks=HookReflect.findClass("com.android.server.wm.ActivityTaskManagerService",loader);
        HookCallback taskLabels=new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.getResult()==null||m.args.length==0)return;
                Object result=m.getResult();List<?> list=result instanceof List?(List<?>)result:(List<?>)Reflect.call(result,"getList");
                for(Object task:list){
                    int id=HookReflect.getIntField(task,"userId");if(!isClone(id))continue;
                    Intent base=(Intent)HookReflect.getObjectField(task,"baseIntent");
                    if(base==null||base.getComponent()==null)continue;
                    ActivityManager.TaskDescription old=(ActivityManager.TaskDescription)HookReflect.getObjectField(task,"taskDescription");
                    if(old==null)continue;
                    ActivityManager.TaskDescription copy=new ActivityManager.TaskDescription(old);
                    HookReflect.callMethod(copy,"setLabel",displayLabel(base.getComponent().getPackageName(),id));
                    HookReflect.setObjectField(task,"taskDescription",copy);
                }
            }
        };
        Hooks.hookAllMethods(tasks,"getRecentTasks",taskLabels);Hooks.hookAllMethods(tasks,"getTasks",taskLabels);
    }
}
