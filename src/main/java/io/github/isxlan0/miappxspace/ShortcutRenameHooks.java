// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.io.IOException;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Injects a synthetic "管理分身" launcher long-press shortcut for clones 900..999. */
final class ShortcutRenameHooks {
    static final String LAUNCHER_PKG="com.miui.home";
    static final String PREFIX="miapp_manage:";
    static final String LABEL="管理分身";
    private static final int FLAG_DYNAMIC=0x1;
    private static final int FLAG_HAS_ICON_FILE=0x8;
    private static final int FLAG_STRINGS_RESOLVED=0x80;
    private static final int FLAG_RETURNED_BY_SERVICE=0x400;
    private static final int SYNTHETIC_FLAGS=FLAG_DYNAMIC|FLAG_HAS_ICON_FILE|FLAG_STRINGS_RESOLVED|FLAG_RETURNED_BY_SERVICE;
    private static final int MAX_RECENT_PACKAGES=128;
    // 72x72 RGBA transparent PNG: HyperOS-style #333333 rounded 6-lobe settings gear outline (684 bytes).
    private static final byte[] ICON_PNG=Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAEgAAABICAYAAABV7bNHAAACc0lEQVR42u1boZLCMBDF1cXh+AIsCoerq8PxBTgcsg53DleHw+H4ibpKXB2uDneX"
            +"zi0zndymJGmvKeS9mZ1hoGTT7eblZZtMJgAAAAAAAAAAvDEWi8W8aYjIb1CW0s7SHtK+FXvQb8tQg7NlgqKzbWjBWVsE52nrUIITSSsdAlT/Jwp1"
            +"aJ2IjwTZkr4La6hpsqfgMoOuLYLJIrrhzCYrNNmWfVyQiJRLW15p4avyrUhbdnYmLZV2oWFxJg75YoaJ1cz0YsYryMeJfBbUh7ovs7EEZ68Rer1p"
            +"G0vN1BSae9/BOThO17GDr9hRHhzeRexVlG1RR6LfU1vjFZkt5Hml8Z8RJzy5qB4iokf/gto8Nfxk5PvqXWRqOOE4oknj6FVkSme54vzm+oQoG1fS"
            +"dpQBKX1edWzzpvQxHyo4U+bpbByHyeEFn1R0jXBof8O0Nx2qsKU6nlu2kUi7W5BsfW0ydD/7DFDSkb/+QzslXgJEzu8MBwnHTjezpCBry67EcPiq"
            +"HHQfkqRTbhFp0GnuxnNOOJIwzDWBFC98cYvidMgACY0OWlmq7ovBYvVio45p9uN0kJgMCSpq/Sl8tdxoxWROZOAnYjKp0v1XU2jzU/hnBFlp8VRj"
            +"Cz+xabYyme1PwHLrMc11u66EyfDXTnPdeIr9FgFSSb1w8FWYkC4C9KEBCnaIgaQxzUMoYqnhY6mBxSrKHSiYoeTqpeSKor07j+C1j/KE8OLQdh2G"
            +"V89m6hibF5SOY/uLwQ1gA1UPfBXuFjwLgsUmTgd5gG3ABlmBjeQGvIKjCB1EZjiHWRy1TVjHoRpBwoE6ywIXjmQCAAAAAAAAwEfgB0zd8tToCYs3"
            +"AAAAAElFTkSuQmCC");
    private static final Map<String,Set<Integer>> recentClones=new ConcurrentHashMap<>();
    private static volatile Constructor<?> sliceCtor;
    private static volatile Field shortcutUserField,shortcutPackageField,shortcutFlagsField;

    static boolean isCloneSlot(int userId){
        return userId==CloneSlots.STOCK||(userId>=CloneRegistry.MIN&&userId<=CloneRegistry.MAX);
    }
    static String shortcutId(int userId){
        if(!isCloneSlot(userId))throw new IllegalArgumentException("Invalid clone userId: "+userId);
        return PREFIX+userId;
    }
    static int parseShortcutUser(String id){
        if(id==null||!id.startsWith(PREFIX)||id.length()<=PREFIX.length())return -1;
        String suffix=id.substring(PREFIX.length());
        for(int i=0;i<suffix.length();i++){
            char c=suffix.charAt(i);
            if(c<'0'||c>'9')return -1;
        }
        int userId;
        try{userId=Integer.parseInt(suffix);}catch(NumberFormatException ignored){return -1;}
        return isCloneSlot(userId)?userId:-1;
    }
    static byte[] iconPng(){return ICON_PNG.clone();}
    static Set<Integer> candidateCloneIds(String pkg,Properties props,Set<Integer> recent){
        LinkedHashSet<Integer> ids=new LinkedHashSet<>();
        ids.add(CloneSlots.STOCK);
        if(props!=null&&pkg!=null){
            String suffix="."+pkg;
            for(String key:props.stringPropertyNames()){
                if(!key.startsWith("app.")||!key.endsWith(suffix))continue;
                int end=key.length()-suffix.length();
                if(end<=4)continue;
                int uid;
                try{uid=Integer.parseInt(key.substring(4,end));}catch(NumberFormatException ignored){continue;}
                if(CloneRegistry.extra(uid,props))ids.add(uid);
            }
        }
        if(recent!=null)for(Integer uid:recent)if(uid!=null&&isCloneSlot(uid))ids.add(uid);
        return ids;
    }
    private static void rememberClone(String pkg,int userId){
        if(recentClones.size()>=MAX_RECENT_PACKAGES&&!recentClones.containsKey(pkg))recentClones.clear();
        recentClones.computeIfAbsent(pkg,k->Collections.newSetFromMap(new ConcurrentHashMap<>())).add(userId);
    }
    private static Context context(Object launcherImpl)throws Exception{
        Object ctx=HookReflect.getObjectField(launcherImpl,"mContext");
        if(ctx instanceof Context)return (Context)ctx;
        if(DisplayHooks.context!=null)return DisplayHooks.context;
        throw new IllegalStateException("LauncherAppsImpl context missing");
    }
    private static boolean callerIsLauncher(Object launcherImpl){
        try{
            Reflect.call(launcherImpl,"verifyCallingPackage",LAUNCHER_PKG);
            return true;
        }catch(Exception ignored){
            return false;
        }
    }
    private static boolean containsShortcut(List<?> items,String id){
        for(Object item:items)if(item instanceof ShortcutInfo&&id.equals(((ShortcutInfo)item).getId()))return true;
        return false;
    }
    private static List<Object> copySliceList(Object slice)throws Exception{
        ArrayList<Object> items=new ArrayList<>();
        if(slice!=null){
            List<?> existing=(List<?>)Reflect.call(slice,"getList");
            if(existing!=null)items.addAll(existing);
        }
        return items;
    }
    private static ShortcutInfo buildShortcut(Context ctx,String id,String pkg,ComponentName activity,int userId)throws Exception{
        ShortcutInfo.Builder builder=new ShortcutInfo.Builder(ctx,id)
                .setShortLabel(LABEL)
                .setLongLabel(LABEL)
                .setRank(0);
        if(activity!=null)builder.setActivity(activity);
        ShortcutInfo info=builder.build();
        shortcutUserField.setInt(info,userId);
        shortcutPackageField.set(info,pkg);
        shortcutFlagsField.setInt(info,SYNTHETIC_FLAGS);
        return info;
    }
    static void install(Class<?> launcher)throws Throwable{
        Class<?> slice=HookReflect.findClass("android.content.pm.ParceledListSlice",launcher.getClassLoader());
        sliceCtor=slice.getConstructor(List.class);
        shortcutUserField=HookReflect.field(ShortcutInfo.class,"mUserId");
        shortcutPackageField=HookReflect.field(ShortcutInfo.class,"mPackageName");
        shortcutFlagsField=HookReflect.field(ShortcutInfo.class,"mFlags");

        if(Hooks.hookAllMethods(launcher,"getShortcuts",new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.args.length<3||!LAUNCHER_PKG.equals(m.args[0])||m.args[1]==null||m.args[2]==null)return;
                Object query=m.args[1];
                String pkg=(String)Reflect.call(query,"getPackage");
                if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())return;
                ComponentName component=(ComponentName)Reflect.call(query,"getActivity");
                int flags=(Integer)Reflect.call(query,"getQueryFlags");
                @SuppressWarnings("unchecked")
                List<String> requestedIds=(List<String>)Reflect.call(query,"getShortcutIds");
                int userId=(Integer)Reflect.call(m.args[2],"getIdentifier");
                boolean matchPinned=(flags&LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)!=0;
                boolean matchDynamic=(flags&LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)!=0;
                boolean matchManifest=(flags&LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)!=0;

                if(!matchPinned&&(matchDynamic||matchManifest)&&DisplayHooks.isClone(userId)){
                    String id=shortcutId(userId);
                    if(requestedIds!=null&&!requestedIds.contains(id))return;
                    rememberClone(pkg,userId);
                    List<Object> items=copySliceList(m.getResult());
                    if(containsShortcut(items,id))return;
                    ComponentName activity=component;
                    if(activity==null&&!items.isEmpty()&&items.get(0) instanceof ShortcutInfo){
                        activity=((ShortcutInfo)items.get(0)).getActivity();
                    }
                    items.add(0,buildShortcut(context(m.thisObject),id,pkg,activity,userId));
                    m.setResult(sliceCtor.newInstance(items));
                    return;
                }

                // HyperOS 4 ShortcutMenuModel icon loader hardcodes flags=11 (PINNED|DYNAMIC|MANIFEST) on user 0.
                // Return matching synthetic entries here without ever affecting user 0's flags=9 long-press menu.
                if(matchPinned&&matchDynamic&&userId==0&&component!=null){
                    Set<Integer> clones=candidateCloneIds(pkg,DisplayHooks.labels(),recentClones.get(pkg));
                    List<Object> items=copySliceList(m.getResult());
                    Context ctx=context(m.thisObject);
                    boolean added=false;
                    for(int cloneId:clones){
                        if(!DisplayHooks.isClone(cloneId))continue;
                        String id=shortcutId(cloneId);
                        if(requestedIds!=null&&!requestedIds.contains(id))continue;
                        if(containsShortcut(items,id))continue;
                        items.add(buildShortcut(ctx,id,pkg,component,0));
                        added=true;
                    }
                    if(added)m.setResult(sliceCtor.newInstance(items));
                }
            }
        }).isEmpty())throw new IllegalStateException("LauncherAppsImpl.getShortcuts missing");

        if(Hooks.hookAllMethods(launcher,"getShortcutIconFd",new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                if(m.args.length<4||!LAUNCHER_PKG.equals(m.args[0])||!(m.args[2] instanceof String))return;
                int cloneId=parseShortcutUser((String)m.args[2]);
                if(cloneId<0||!DisplayHooks.isClone(cloneId))return;
                if(!callerIsLauncher(m.thisObject))return;
                ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
                try(ParcelFileDescriptor.AutoCloseOutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])){
                    out.write(ICON_PNG);
                }catch(Throwable error){
                    try{pipe[0].close();}catch(IOException ignored){}
                    throw error;
                }
                m.setResult(pipe[0]);
            }
        }).isEmpty())throw new IllegalStateException("LauncherAppsImpl.getShortcutIconFd missing");

        if(Hooks.hookAllMethods(launcher,"startShortcut",new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                if(m.args.length<8||!LAUNCHER_PKG.equals(m.args[1])||!(m.args[2] instanceof String)||!(m.args[4] instanceof String))return;
                int cloneId=parseShortcutUser((String)m.args[4]);
                if(cloneId<0)return;
                if(!callerIsLauncher(m.thisObject))return;
                String pkg=(String)m.args[2];
                if(!Registry.PACKAGE.matcher(pkg).matches()||!DisplayHooks.isClone(cloneId)){
                    m.setResult(Boolean.FALSE);
                    return;
                }
                Context ctx=context(m.thisObject);
                Intent intent=new Intent()
                        .setClassName("com.miui.securitycore",NativePages.DETAIL)
                        .putExtra("package_name",pkg)
                        .putExtra(NativePages.USER,cloneId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
                long token=Binder.clearCallingIdentity();
                try{
                    Reflect.call(ctx,"startActivityAsUser",intent,UserHandle.getUserHandleForUid(0));
                }finally{
                    Binder.restoreCallingIdentity(token);
                }
                m.setResult(Boolean.TRUE);
            }
        }).isEmpty())throw new IllegalStateException("LauncherAppsImpl.startShortcut missing");
    }
}
