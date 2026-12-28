// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.content.pm.ApplicationInfo;
import android.os.SystemClock;
import java.util.*;

/** Shared whole-account cleanup: verify ownership/type for each target before removing it. */
final class ProfileReset {
    interface Writer { void write(Properties p)throws Exception; }
    interface Sleeper { void sleep(long ms); }
    interface RegistryUpdate { void apply(Properties p)throws Exception; }
    interface RegistryGate { void run(RegistryUpdate update)throws Exception; }
    static final class Plan {
        final int[] ids,stale;
        final List<String> skipped;
        final boolean hasStale;
        Plan(int[] ids,int[] stale,List<String> skipped,boolean hasStale){
            this.ids=ids;this.stale=stale;this.skipped=skipped;this.hasStale=hasStale;
        }
    }
    static Object info(Object users,int id)throws Exception{
        return Reflect.call(users,"getUserInfo",id);
    }
    static Object verifyRemovable(Object users,int id,Properties p,boolean own)throws Exception{
        Object user=info(users,id);
        if(user==null)return null;
        verifyUser(user,id,p,own);
        return user;
    }
    static void verifyUser(Object user,int id,Properties p,boolean own)throws Exception{
        // Allow partial=true during deletion so an interrupted/timed-out removal can be retried safely,
        // while keeping strict CLONE type, parent-0, XSpace flag and module ownership checks.
        if(!CloneRegistry.TYPE.equals(ProfileControl.field(user,"userType"))||
                !Integer.valueOf(0).equals(ProfileControl.field(user,"profileGroupId"))||
                (((Integer)ProfileControl.field(user,"flags"))&CloneRegistry.FLAG)==0)
            throw new IllegalStateException("Not a parent-0 XSpace CLONE profile: "+id);
        if(own&&id!=999){
            String recorded=p.getProperty("space."+id);
            String serial=ProfileControl.field(user,"serialNumber").toString();
            String pending=p.getProperty("pending."+id);
            boolean ownedSerial=serial.equals(recorded);
            boolean ownedPending=pending!=null&&("pending:"+pending).equals(recorded)&&CloneRegistry.name(id).equals(ProfileControl.field(user,"name"));
            if(!ownedSerial&&!ownedPending)throw new IllegalStateException("Profile ownership/serial mismatch; refusing operation on "+id);
        }
    }
    static boolean hasKeys(Properties p,int id){
        if(p.containsKey("space."+id)||p.containsKey("pending."+id))return true;
        String appPrefix="app."+id+".",labelPrefix="label."+id+".";
        for(String key:p.stringPropertyNames())if(key.startsWith(appPrefix)||key.startsWith(labelPrefix))return true;
        return false;
    }
    static int[] toArray(List<Integer> list){
        int[] ids=new int[list.size()];for(int i=0;i<ids.length;i++)ids[i]=list.get(i);return ids;
    }
    static Plan plan(Object users,Properties p)throws Exception{
        ArrayList<Integer> targets=new ArrayList<>(),stale=new ArrayList<>();
        ArrayList<String> skipped=new ArrayList<>();
        Object stock=info(users,999);
        if(stock!=null){
            try{verifyUser(stock,999,p,false);targets.add(999);}
            catch(IllegalStateException e){skipped.add("999: "+e.getMessage());}
        }else if(hasKeys(p,999))stale.add(999);
        for(int id=CloneRegistry.MAX;id>=CloneRegistry.MIN;id--){
            boolean registered=CloneRegistry.extra(id,p);
            if(!registered&&!hasKeys(p,id))continue;
            Object user=info(users,id);
            if(user==null){stale.add(id);continue;}
            if(!registered)continue;
            try{verifyUser(user,id,p,true);targets.add(id);}
            catch(IllegalStateException e){skipped.add(id+": "+e.getMessage());}
        }
        return new Plan(toArray(targets),toArray(stale),Collections.unmodifiableList(skipped),!stale.isEmpty());
    }
    static int[] plan(Properties p)throws Exception{
        return plan(ProfileControl.userService(),p).ids;
    }
    static void forget(Properties p,int id)throws Exception{
        forget(p,id,CloneRegistry::write);
    }
    static void forget(Properties p,int id,Writer writer)throws Exception{
        boolean changed=p.remove("space."+id)!=null;
        if(p.remove("pending."+id)!=null)changed=true;
        String appPrefix="app."+id+".",labelPrefix="label."+id+".";
        for(String key:new HashSet<>(p.stringPropertyNames()))if(key.startsWith(appPrefix)||key.startsWith(labelPrefix)){
            p.remove(key);changed=true;
        }
        if(changed)writer.write(p);
    }
    static final class PrunePlan {
        final int[] emptySpaces;
        final List<String> staleKeys;
        PrunePlan(int[] emptySpaces,List<String> staleKeys){this.emptySpaces=emptySpaces;this.staleKeys=staleKeys;}
    }
    static final class PruneResult {
        final int removedSpaces,prunedKeys;
        PruneResult(int removedSpaces,int prunedKeys){this.removedSpaces=removedSpaces;this.prunedKeys=prunedKeys;}
    }
    static Set<String> thirdPartyPackages(Object pm,int id)throws Exception{
        Object slice=Reflect.call(pm,"getInstalledApplications",0L,id);
        List<?> apps=slice instanceof List?(List<?>)slice:slice==null?Collections.emptyList():(List<?>)Reflect.call(slice,"getList");
        HashSet<String> pkgs=new HashSet<>();
        if(apps!=null)for(Object item:apps){
            int flags=item instanceof ApplicationInfo?((ApplicationInfo)item).flags:(Integer)ProfileControl.field(item,"flags");
            String pkg=item instanceof ApplicationInfo?((ApplicationInfo)item).packageName:(String)ProfileControl.field(item,"packageName");
            if(pkg!=null&&(flags&ApplicationInfo.FLAG_INSTALLED)!=0&&(flags&ApplicationInfo.FLAG_SYSTEM)==0)pkgs.add(pkg);
        }
        return pkgs;
    }
    static PrunePlan prunePlan(Object users,Object pm,Properties p)throws Exception{
        ArrayList<Integer> emptySpaces=new ArrayList<>();
        ArrayList<String> staleKeys=new ArrayList<>();
        HashMap<Integer,Set<String>> installedByUser=new HashMap<>();
        for(int id=CloneRegistry.MAX;id>=CloneRegistry.MIN;id--){
            boolean registered=CloneRegistry.extra(id,p);
            if(!registered&&!hasKeys(p,id))continue;
            Object user=info(users,id);
            if(user==null){
                if(p.containsKey("space."+id))staleKeys.add("space."+id);
                if(p.containsKey("pending."+id))staleKeys.add("pending."+id);
                String ap="app."+id+".",lp="label."+id+".";
                for(String k:p.stringPropertyNames())if(k.startsWith(ap)||k.startsWith(lp))staleKeys.add(k);
                continue;
            }
            if(!registered)continue;
            try{verifyUser(user,id,p,true);}catch(IllegalStateException skipped){continue;}
            if(Boolean.TRUE.equals(ProfileControl.field(user,"partial"))){emptySpaces.add(id);continue;}
            Set<String> pkgs=thirdPartyPackages(pm,id);
            if(pkgs.isEmpty()){emptySpaces.add(id);continue;}
            installedByUser.put(id,pkgs);
        }
        Object stock=info(users,999);
        Set<String> stockPkgs=stock!=null&&!Boolean.TRUE.equals(ProfileControl.field(stock,"partial"))?thirdPartyPackages(pm,999):null;
        for(String k:new TreeSet<>(p.stringPropertyNames())){
            boolean isApp=k.startsWith("app."),isLabel=k.startsWith("label.");
            if(!isApp&&!isLabel)continue;
            int prefixLen=isApp?4:6;
            int dot=k.indexOf('.',prefixLen);
            if(dot<=prefixLen||dot>=k.length()-1)continue;
            int id;try{id=Integer.parseInt(k.substring(prefixLen,dot));}catch(NumberFormatException ignored){continue;}
            String pkg=k.substring(dot+1);
            if(id==999){
                if(stock==null||(stockPkgs!=null&&!stockPkgs.contains(pkg)))staleKeys.add(k);
            }else if(installedByUser.containsKey(id)){
                if(!installedByUser.get(id).contains(pkg))staleKeys.add(k);
            }
        }
        return new PrunePlan(toArray(emptySpaces),Collections.unmodifiableList(staleKeys));
    }
    static PruneResult pruneEmpty(Object users,Object pm,Properties p)throws Exception{
        return pruneEmpty(users,pm,p,240,250,CloneRegistry::write,SystemClock::sleep);
    }
    static PruneResult pruneEmpty(Object users,Object pm,Properties p,int maxWaitAttempts,long sleepMs,Writer writer,Sleeper sleeper)throws Exception{
        return pruneEmpty(users,pm,maxWaitAttempts,sleepMs,sleeper,update->{update.apply(p);},writer);
    }
    /** Runs slow removeUser + polling outside registry locks; only short verify/forget steps enter gate. */
    static PruneResult pruneEmpty(Object users,Object pm,int maxWaitAttempts,long sleepMs,Sleeper sleeper,RegistryGate gate,Writer writer)throws Exception{
        PrunePlan[] initialPlan={null};
        gate.run(p->{initialPlan[0]=prunePlan(users,pm,p);});
        PrunePlan plan=initialPlan[0];
        ArrayList<String> failures=new ArrayList<>();
        int removedSpaces=0;
        for(int id:plan.emptySpaces){
            boolean[] shouldRemove={false};
            gate.run(p->{
                if(p.containsKey("pending."+id))return;
                try{
                    Object user=verifyRemovable(users,id,p,true);
                    if(user==null){forget(p,id,writer);return;}
                    if(!Boolean.TRUE.equals(ProfileControl.field(user,"partial"))&&!thirdPartyPackages(pm,id).isEmpty())return;
                    shouldRemove[0]=true;
                }catch(IllegalStateException e){
                    failures.add(id+": "+e.getMessage());
                }
            });
            if(!shouldRemove[0])continue;
            boolean removed=Boolean.TRUE.equals(Reflect.call(users,"removeUser",id));
            if(!removed&&info(users,id)!=null){failures.add("无法删除空分身空间 "+id);continue;}
            for(int attempt=0;attempt<maxWaitAttempts&&info(users,id)!=null;attempt++)sleeper.sleep(sleepMs);
            if(info(users,id)!=null){failures.add("空分身空间 "+id+" 仍在清理");continue;}
            gate.run(p->forget(p,id,writer));
            removedSpaces++;
        }
        int[] prunedKeys={0};
        gate.run(p->{
            // Recompute stale keys on fresh registry so concurrent add/rename changes are never clobbered.
            PrunePlan fresh=prunePlan(users,pm,p);
            boolean changed=false;
            for(String key:fresh.staleKeys)if(p.remove(key)!=null){prunedKeys[0]++;changed=true;}
            if(changed)writer.write(p);
        });
        if(!failures.isEmpty())throw new IllegalStateException("部分残留空间清理未完成："+String.join("；",failures)+"。");
        return new PruneResult(removedSpaces,prunedKeys[0]);
    }
    /** Reclaims a single owned empty module space (900..998); never touches 0, 999, pending, or active spaces. */
    static boolean reclaimIfEmpty(Object users,Object pm,int id,Properties p,int maxWaitAttempts,long sleepMs,Writer writer,Sleeper sleeper)throws Exception{
        return reclaimIfEmpty(users,pm,id,maxWaitAttempts,sleepMs,sleeper,update->update.apply(p),writer);
    }
    static boolean reclaimIfEmpty(Object users,Object pm,int id,int maxWaitAttempts,long sleepMs,Sleeper sleeper,RegistryGate gate,Writer writer)throws Exception{
        if(id<CloneRegistry.MIN||id>CloneRegistry.MAX)return false;
        boolean[] alreadyForgotten={false},shouldRemove={false};
        gate.run(p->{
            if(!CloneRegistry.extra(id,p)||p.containsKey("pending."+id))return;
            Object user;
            try{user=verifyRemovable(users,id,p,true);}
            catch(IllegalStateException unowned){return;}
            if(user==null){forget(p,id,writer);alreadyForgotten[0]=true;return;}
            if(!Boolean.TRUE.equals(ProfileControl.field(user,"partial"))&&!thirdPartyPackages(pm,id).isEmpty())return;
            shouldRemove[0]=true;
        });
        if(alreadyForgotten[0])return true;
        if(!shouldRemove[0])return false;
        boolean removed=Boolean.TRUE.equals(Reflect.call(users,"removeUser",id));
        if(!removed&&info(users,id)!=null)return false;
        for(int attempt=0;attempt<maxWaitAttempts&&info(users,id)!=null;attempt++)sleeper.sleep(sleepMs);
        if(info(users,id)!=null)return false;
        gate.run(p->forget(p,id,writer));
        return true;
    }
    static void remove(Properties p)throws Exception{
        remove(ProfileControl.userService(),p);
    }
    static void remove(Object users,Properties p)throws Exception{
        remove(users,p,240,250,CloneRegistry::write,SystemClock::sleep);
    }
    static void remove(Object users,Properties p,int maxWaitAttempts,long sleepMs,Writer writer,Sleeper sleeper)throws Exception{
        Plan plan=plan(users,p);
        ArrayList<String> failures=new ArrayList<>(plan.skipped);
        // Module spaces first; the stock profile is removed after module spaces.
        for(int pass=0;pass<2;pass++)for(int id:plan.ids)if((id==999)==(pass==1)){
            try{
                Object user=verifyRemovable(users,id,p,id!=999);
                if(user==null){forget(p,id,writer);continue;}
            }catch(IllegalStateException e){
                failures.add(id+": "+e.getMessage());continue;
            }
            boolean removed=Boolean.TRUE.equals(Reflect.call(users,"removeUser",id));
            if(!removed&&info(users,id)!=null){
                failures.add("无法删除分身空间 "+id);continue;
            }
            for(int attempt=0;attempt<maxWaitAttempts&&info(users,id)!=null;attempt++)sleeper.sleep(sleepMs);
            if(info(users,id)!=null){
                failures.add("分身空间 "+id+" 仍在清理（记录已保留）");continue;
            }
            forget(p,id,writer);
        }
        for(int id=CloneRegistry.MAX;id>=CloneRegistry.MIN;id--)if(hasKeys(p,id)&&info(users,id)==null)forget(p,id,writer);
        if(info(users,999)==null)forget(p,999,writer);
        if(!failures.isEmpty())throw new IllegalStateException("部分分身清理未完成："+String.join("；",failures)+"。其余已清理，请重试或重启后再试。");
    }
}
