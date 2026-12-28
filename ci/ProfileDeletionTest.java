package io.github.isxlan0.miappxspace;

import android.content.pm.ApplicationInfo;
import java.util.*;

/** Host unit tests for ProfileReset and ProfileBackend deletion/reset invariants. */
public final class ProfileDeletionTest {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}

    public static final class FakeUser {
        public int id,flags,serialNumber,profileGroupId;
        public String name,userType;
        public boolean partial;
        FakeUser(int id,int serial,String name,String userType,int parent,int flags,boolean partial){
            this.id=id;this.serialNumber=serial;this.name=name;this.userType=userType;
            this.profileGroupId=parent;this.flags=flags;this.partial=partial;
        }
        static FakeUser cloneUser(int id,int serial){
            return new FakeUser(id,serial,id==999?"XSpace":CloneRegistry.name(id),CloneRegistry.TYPE,0,CloneRegistry.FLAG,false);
        }
    }

    public static final class FakeUserManager {
        final Map<Integer,FakeUser> users=new LinkedHashMap<>();
        final List<Integer> removeCalls=new ArrayList<>();
        final Set<Integer> failRemove=new HashSet<>();
        final Map<Integer,Integer> pollsBeforeGone=new HashMap<>();
        final Set<Integer> stuckRemoving=new HashSet<>();
        final Set<Integer> disappearBeforeRemove=new HashSet<>();

        void put(FakeUser u){users.put(u.id,u);}
        public FakeUser getUserInfo(int id){
            FakeUser u=users.get(id);
            if(u!=null&&pollsBeforeGone.containsKey(id)){
                int left=pollsBeforeGone.get(id);
                if(left<=0){pollsBeforeGone.remove(id);users.remove(id);return null;}
                pollsBeforeGone.put(id,left-1);
            }
            return u;
        }
        public boolean removeUser(int id){
            removeCalls.add(id);
            if(disappearBeforeRemove.remove(id)){users.remove(id);return false;}
            if(failRemove.contains(id))return false;
            FakeUser u=users.get(id);
            if(u==null)return false;
            u.partial=true;
            if(!stuckRemoving.contains(id)&&!pollsBeforeGone.containsKey(id))users.remove(id);
            return true;
        }
    }

    public static final class FakeApp {
        public int flags;
        public String packageName;
        FakeApp(String pkg,int flags){this.packageName=pkg;this.flags=flags;}
    }

    public static final class FakePackageManager {
        final Map<String,FakeApp> apps=new HashMap<>();
        void put(int user,String pkg,int flags){apps.put(user+":"+pkg,new FakeApp(pkg,flags));}
        public Object getApplicationInfo(String pkg,long flags,int user){return apps.get(user+":"+pkg);}
        public List<FakeApp> getInstalledApplications(long flags,int user){
            ArrayList<FakeApp> list=new ArrayList<>();
            String prefix=user+":";
            for(Map.Entry<String,FakeApp> e:apps.entrySet())if(e.getKey().startsWith(prefix))list.add(e.getValue());
            return list;
        }
    }

    static void testNormalAndStockAbsent()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        ums.put(FakeUser.cloneUser(998,1001));
        ums.put(FakeUser.cloneUser(997,1002));
        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("app.998.com.example.a","1001");
        p.setProperty("label.998.com.example.a","Work");
        p.setProperty("space.997","1002");
        p.setProperty("app.997.com.example.a","1002");
        // Stock 999 absent, module spaces 998 & 997 present.
        ProfileReset.Plan plan=ProfileReset.plan(ums,p);
        check(Arrays.equals(plan.ids,new int[]{998,997}),"plan without 999: "+Arrays.toString(plan.ids));
        check(!plan.hasStale&&plan.skipped.isEmpty(),"clean plan expected");
        int[] writes={0};
        ProfileReset.remove(ums,p,5,0,props->writes[0]++,ms->{});
        check(ums.removeCalls.equals(Arrays.asList(998,997)),"remove calls: "+ums.removeCalls);
        check(p.isEmpty(),"registry must be empty after reset: "+p);
        check(writes[0]==2,"expected one write per removed space, got "+writes[0]);

        // With stock 999 present, module spaces must be removed before 999.
        ums=new FakeUserManager();
        ums.put(FakeUser.cloneUser(999,500));
        ums.put(FakeUser.cloneUser(998,1001));
        ums.pollsBeforeGone.put(998,2);
        p=new Properties();
        p.setProperty("space.998","1001");
        ProfileReset.remove(ums,p,5,0,props->{},ms->{});
        check(ums.removeCalls.equals(Arrays.asList(998,999)),"module spaces must precede 999: "+ums.removeCalls);
        check(ums.users.isEmpty()&&p.isEmpty(),"all spaces and records cleared");
    }

    static void testPartialAndPendingCleanup()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        // 998: partial=true (e.g. interrupted previous removal retry)
        FakeUser partial=FakeUser.cloneUser(998,1001);partial.partial=true;ums.put(partial);
        // 997: interrupted creation with matching pending token and exact module name
        ums.put(FakeUser.cloneUser(997,1002));
        // 996: pending token present, but user name does NOT match module name -> must refuse!
        ums.put(new FakeUser(996,1003,"Foreign Profile",CloneRegistry.TYPE,0,CloneRegistry.FLAG,false));
        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("space.997","pending:tok-997");p.setProperty("pending.997","tok-997");
        p.setProperty("space.996","pending:tok-996");p.setProperty("pending.996","tok-996");

        ProfileReset.Plan plan=ProfileReset.plan(ums,p);
        check(Arrays.equals(plan.ids,new int[]{998,997}),"partial & matching pending planned: "+Arrays.toString(plan.ids));
        check(plan.skipped.size()==1&&plan.skipped.get(0).startsWith("996:"),"foreign pending must be skipped");

        boolean threw=false;
        try{ProfileReset.remove(ums,p,5,0,props->{},ms->{});}
        catch(IllegalStateException expected){threw=expected.getMessage().contains("996");}
        check(threw,"skipped unowned profile must be reported, never swallowed");
        check(!ums.removeCalls.contains(996)&&ums.users.containsKey(996),"foreign profile 996 must never be removed");
        check(!ums.users.containsKey(998)&&!ums.users.containsKey(997),"998 and 997 must be removed despite 996 mismatch");
        check(!p.containsKey("space.998")&&!p.containsKey("space.997")&&!p.containsKey("pending.997"),"cleaned spaces forgotten");
        check(p.containsKey("space.996"),"unremoved 996 record retained");
    }

    static void testSafetyAndPartialFailureContinuation()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        // 999: valid stock
        ums.put(FakeUser.cloneUser(999,500));
        // 998: serial mismatch (unowned) -> must NOT delete
        ums.put(FakeUser.cloneUser(998,9999));
        // 997: wrong userType (work profile) -> must NOT delete
        ums.put(new FakeUser(997,1002,CloneRegistry.name(997),"android.os.usertype.profile.MANAGED",0,CloneRegistry.FLAG,false));
        // 996: removeUser returns false -> must report failure, keep record, and continue to 995 & 999
        ums.put(FakeUser.cloneUser(996,1003));ums.failRemove.add(996);
        // 995: stuck in cleanup (timeout) -> must report failure, keep record, and continue to 994 & 999
        ums.put(FakeUser.cloneUser(995,1004));ums.stuckRemoving.add(995);
        // 994: valid owned -> must succeed
        ums.put(FakeUser.cloneUser(994,1005));
        // 993: already absent externally (stale registry record) -> must be forgotten
        // 992: disappears right before removeUser -> must be forgotten cleanly
        ums.put(FakeUser.cloneUser(992,1007));ums.disappearBeforeRemove.add(992);

        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("space.997","1002");
        p.setProperty("space.996","1003");
        p.setProperty("space.995","1004");
        p.setProperty("space.994","1005");
        p.setProperty("space.993","1006");p.setProperty("app.993.com.example.stale","1006");
        p.setProperty("space.992","1007");

        ProfileReset.Plan plan=ProfileReset.plan(ums,p);
        check(Arrays.equals(plan.ids,new int[]{999,996,995,994,992}),"planned valid IDs: "+Arrays.toString(plan.ids));
        check(Arrays.equals(plan.stale,new int[]{993})&&plan.hasStale,"stale 993 detected");
        check(plan.skipped.size()==2,"998 and 997 skipped");

        String error=null;
        try{ProfileReset.remove(ums,p,3,0,props->{},ms->{});}
        catch(IllegalStateException expected){error=expected.getMessage();}
        check(error!=null&&error.contains("998")&&error.contains("997")&&error.contains("996")&&error.contains("995"),"error must report all failed/skipped IDs: "+error);
        check(!ums.removeCalls.contains(998)&&!ums.removeCalls.contains(997),"unowned/non-CLONE never passed to removeUser");
        check(!ums.users.containsKey(994)&&!ums.users.containsKey(992)&&!ums.users.containsKey(999),"994, 992 and 999 must all be deleted");
        check(!p.containsKey("space.994")&&!p.containsKey("space.993")&&!p.containsKey("app.993.com.example.stale")&&!p.containsKey("space.992"),"deleted and stale records forgotten");
        check(p.containsKey("space.996")&&p.containsKey("space.995"),"failed/timed-out records preserved for retry");
    }

    static void testStaleOnlyPlan()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("app.998.com.example.x","1001");
        ProfileReset.Plan plan=ProfileReset.plan(ums,p);
        check(plan.ids.length==0&&plan.hasStale,"stale-only plan must flag hasStale");
        ProfileReset.remove(ums,p,3,0,props->{},ms->{});
        check(p.isEmpty(),"stale-only reset must clear registry");
    }

    static void testModuleAppRemoval()throws Exception{
        FakePackageManager pm=new FakePackageManager();
        Properties p=new Properties();
        p.setProperty("space.998","1001");
        // Case 1: app.<id>.<pkg> missing while space.998 is owned & app is installed third-party -> must remove cleanly!
        pm.put(998,"com.example.app",ApplicationInfo.FLAG_INSTALLED);
        List<String> deleted=new ArrayList<>();
        ProfileBackend.removeModuleApp(pm,"com.example.app",998,p,props->{},(pkg,id)->deleted.add(id+":"+pkg));
        check(deleted.equals(Collections.singletonList("998:com.example.app")),"missing app.<id>.<pkg> must still uninstall user app");

        // Case 2: externally uninstalled app with stale app.<id>.<pkg> and label.<id>.<pkg> -> must clean registry without invoking deleter!
        p.setProperty("app.998.com.example.gone","1001");
        p.setProperty("label.998.com.example.gone","Alias");
        deleted.clear();
        int[] writes={0};
        ProfileBackend.removeModuleApp(pm,"com.example.gone",998,p,props->writes[0]++,(pkg,id)->deleted.add(id+":"+pkg));
        check(deleted.isEmpty(),"already-uninstalled app must not invoke deleter");
        check(!p.containsKey("app.998.com.example.gone")&&!p.containsKey("label.998.com.example.gone")&&writes[0]==1,"stale app & label keys cleaned");

        // Case 3: system app in module space -> must be refused with SecurityException!
        pm.put(998,"com.android.systempkg",ApplicationInfo.FLAG_INSTALLED|ApplicationInfo.FLAG_SYSTEM);
        boolean refused=false;
        try{ProfileBackend.removeModuleApp(pm,"com.android.systempkg",998,p,props->{},(pkg,id)->deleted.add(id+":"+pkg));}
        catch(SecurityException expected){refused=true;}
        check(refused&&deleted.isEmpty(),"system apps must never be removed");
    }

    static void testHealthGatingForCleanup()throws Exception{
        java.lang.reflect.Field statusField=RuntimeHealth.class.getDeclaredField("status");
        statusField.setAccessible(true);
        Properties status=(Properties)statusField.get(null);
        // Starting state blocks cleanup, query and add.
        status.setProperty("state","starting");
        for(String op:new String[]{"add","remove","reset","reset-plan","instances"}){
            boolean blocked=false;
            try{ProfileBackend.requireOperationReady(op);}catch(IllegalStateException expected){blocked=true;}
            check(blocked,"starting state must block "+op);
        }
        ProfileBackend.requireOperationReady("spaces");

        // Error state after hook installation still blocks add/start, but MUST allow cleanup & query ops!
        status.setProperty("state","error");
        status.setProperty("detail","test callback failure");
        boolean addBlocked=false,startBlocked=false;
        try{ProfileBackend.requireOperationReady("add");}catch(IllegalStateException expected){addBlocked=true;}
        try{ProfileBackend.requireOperationReady("start");}catch(IllegalStateException expected){startBlocked=true;}
        check(addBlocked&&startBlocked,"error state must still block add/start");
        for(String op:new String[]{"spaces","instances","stock-instance","module-instances","reset-plan","reset","remove"}){
            ProfileBackend.requireOperationReady(op);
        }
        // Ready state allows everything.
        status.setProperty("state","ready");
        status.remove("detail");
        for(String op:new String[]{"spaces","add","start","remove","reset","reset-plan","instances"}){
            ProfileBackend.requireOperationReady(op);
        }
        check(ProfileBackend.queryOp("reset-plan")&&ProfileBackend.queryOp("instances"),"query ops run outside mutation lock");
        check(!ProfileBackend.queryOp("reset")&&!ProfileBackend.queryOp("remove")&&!ProfileBackend.queryOp("add"),"mutations stay serialized");
    }

    static void testPruneEmptyAndStaleResiduals()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        FakePackageManager pm=new FakePackageManager();
        ums.put(FakeUser.cloneUser(999,500));
        ums.put(FakeUser.cloneUser(998,1001));
        ums.put(FakeUser.cloneUser(997,1002));
        ums.put(FakeUser.cloneUser(996,9999)); // unowned serial -> never removed
        // 999 has no third-party apps (stock 999 must NEVER be removed by pruneEmpty).
        // 998 has one installed third-party app + one desktop-uninstalled stale app/label.
        pm.put(998,"com.android.systemui",ApplicationInfo.FLAG_INSTALLED|ApplicationInfo.FLAG_SYSTEM);
        pm.put(998,"com.facebook.aura",ApplicationInfo.FLAG_INSTALLED);
        // 997 has ONLY system apps -> empty clone space -> must be removed!
        pm.put(997,"com.android.phone",ApplicationInfo.FLAG_INSTALLED|ApplicationInfo.FLAG_SYSTEM);
        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("app.998.com.facebook.aura","1001");
        p.setProperty("label.998.com.facebook.aura","MuseCustom");
        p.setProperty("app.998.com.gone.app","1001");
        p.setProperty("label.998.com.gone.app","OldAlias");
        p.setProperty("space.997","1002");
        p.setProperty("app.997.com.gone.app","1002");
        p.setProperty("label.997.com.gone.app","GoneAlias");
        p.setProperty("space.996","1003"); // mismatched serial
        p.setProperty("label.999.com.gone.stock","StockStale");
        p.setProperty("space.995","1004"); // user already absent

        ProfileReset.PrunePlan plan=ProfileReset.prunePlan(ums,pm,p);
        check(Arrays.equals(plan.emptySpaces,new int[]{997}),"only owned empty 997 planned: "+Arrays.toString(plan.emptySpaces));
        check(plan.staleKeys.contains("app.998.com.gone.app")&&plan.staleKeys.contains("label.998.com.gone.app")&&
              plan.staleKeys.contains("label.999.com.gone.stock")&&plan.staleKeys.contains("space.995"),
              "stale keys planned: "+plan.staleKeys);
        check(!plan.staleKeys.contains("app.998.com.facebook.aura")&&!plan.staleKeys.contains("label.998.com.facebook.aura"),
              "active app & label must be preserved");

        ProfileReset.PruneResult r=ProfileReset.pruneEmpty(ums,pm,p,5,0,props->{},ms->{});
        check(r.removedSpaces==1&&r.prunedKeys==4,"removedSpaces="+r.removedSpaces+" prunedKeys="+r.prunedKeys);
        check(!ums.users.containsKey(997)&&ums.users.containsKey(998)&&ums.users.containsKey(999)&&ums.users.containsKey(996),
              "only empty owned 997 removed; active 998, stock 999, unowned 996 kept");
        check("1001".equals(p.getProperty("app.998.com.facebook.aura"))&&"MuseCustom".equals(p.getProperty("label.998.com.facebook.aura")),
              "active clone data intact");
        check(!p.containsKey("app.998.com.gone.app")&&!p.containsKey("label.998.com.gone.app")&&!p.containsKey("space.997")&&!p.containsKey("space.995")&&!p.containsKey("label.999.com.gone.stock"),
              "all residual keys cleaned");
    }

    static void testAutoReclaimOnRemoveAndExternalUninstall()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        FakePackageManager pm=new FakePackageManager();
        ums.put(FakeUser.cloneUser(999,500));
        ums.put(FakeUser.cloneUser(998,1001));
        ums.put(FakeUser.cloneUser(997,1002));
        ums.put(FakeUser.cloneUser(996,1003));
        ums.put(FakeUser.cloneUser(995,9999)); // mismatched serial -> unowned
        ums.put(FakeUser.cloneUser(994,1005)); // pending creation -> must never be reclaimed

        // 998 has two apps: removing one must keep 998; removing the last must reclaim 998.
        pm.put(998,"com.example.a",ApplicationInfo.FLAG_INSTALLED);
        pm.put(998,"com.example.b",ApplicationInfo.FLAG_INSTALLED);
        pm.put(998,"com.android.systemui",ApplicationInfo.FLAG_INSTALLED|ApplicationInfo.FLAG_SYSTEM);
        // 997 had its only third-party app externally uninstalled (only system app left).
        pm.put(997,"com.android.phone",ApplicationInfo.FLAG_INSTALLED|ApplicationInfo.FLAG_SYSTEM);
        // 996 still has com.example.c installed (simulates stale uninstall event after re-install).
        pm.put(996,"com.example.c",ApplicationInfo.FLAG_INSTALLED);
        // 999 has no third-party apps (stock 999 must NEVER be reclaimed).

        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("app.998.com.example.a","1001");
        p.setProperty("label.998.com.example.a","A3");
        p.setProperty("app.998.com.example.b","1001");
        p.setProperty("space.997","1002");
        p.setProperty("app.997.com.example.gone","1002");
        p.setProperty("label.997.com.example.gone","Gone4");
        p.setProperty("space.996","1003");
        p.setProperty("app.996.com.example.c","1003");
        p.setProperty("space.995","1004");
        p.setProperty("app.995.com.example.x","1004");
        p.setProperty("space.994","pending:tok-994");
        p.setProperty("pending.994","tok-994");

        int[] writes={0};
        ProfileReset.Writer counter=props->writes[0]++;
        // Remove first app in 998: another third-party app remains -> space 998 stays.
        ProfileBackend.removeModuleApp(pm,"com.example.a",998,p,counter,(pkg,id)->pm.apps.remove(id+":"+pkg));
        check(!ProfileReset.reclaimIfEmpty(ums,pm,998,p,5,0,counter,ms->{}),"non-empty 998 must not be reclaimed");
        check(ums.users.containsKey(998)&&p.containsKey("space.998")&&!p.containsKey("app.998.com.example.a")&&!p.containsKey("label.998.com.example.a"),"998 keeps space and second app");

        // Remove last app in 998: only system apps remain -> space 998 reclaimed and forgotten!
        ProfileBackend.removeModuleApp(pm,"com.example.b",998,p,counter,(pkg,id)->pm.apps.remove(id+":"+pkg));
        check(ProfileReset.reclaimIfEmpty(ums,pm,998,p,5,0,counter,ms->{}),"empty 998 must be reclaimed");
        check(!ums.users.containsKey(998)&&!p.containsKey("space.998")&&!p.containsKey("app.998.com.example.b"),"998 user and keys forgotten");

        // External uninstall of last app in 997 -> cleans app/label keys AND reclaims 997!
        check(ProfileBackend.reclaimAfterExternalUninstall(ums,pm,997,"com.example.gone",p,5,0,counter,ms->{}),"external uninstall must reclaim empty 997");
        check(!ums.users.containsKey(997)&&!p.containsKey("space.997")&&!p.containsKey("app.997.com.example.gone")&&!p.containsKey("label.997.com.example.gone"),"997 fully cleaned");

        // Stale external uninstall event when app is actually still installed in 996 -> ignored!
        check(!ProfileBackend.reclaimAfterExternalUninstall(ums,pm,996,"com.example.c",p,5,0,counter,ms->{}),"installed app must abort external reclaim");
        check(ums.users.containsKey(996)&&p.containsKey("app.996.com.example.c"),"996 untouched");

        // Stock 999, owner 0, unowned 995, and pending 994 must NEVER be reclaimed!
        check(!ProfileReset.reclaimIfEmpty(ums,pm,999,p,5,0,counter,ms->{}),"stock 999 must never be reclaimed");
        check(!ProfileReset.reclaimIfEmpty(ums,pm,0,p,5,0,counter,ms->{}),"owner 0 must never be reclaimed");
        check(!ProfileBackend.reclaimAfterExternalUninstall(ums,pm,999,"com.example.gone",p,5,0,counter,ms->{}),"external uninstall ignores 999");
        check(!ProfileBackend.reclaimAfterExternalUninstall(ums,pm,995,"com.example.x",p,5,0,counter,ms->{}),"unowned 995 must never be reclaimed");
        check(!ProfileBackend.reclaimAfterExternalUninstall(ums,pm,994,"com.example.x",p,5,0,counter,ms->{}),"pending 994 must never be reclaimed");
        check(ums.users.containsKey(999)&&ums.users.containsKey(995)&&ums.users.containsKey(994)&&p.containsKey("pending.994"),"protected spaces remain intact");
        check(writes[0]>=4,"registry writer called for app removals and forgets: "+writes[0]);
    }

    static void testPruneAndReclaimDoNotHoldLockDuringSlowRemoval()throws Exception{
        FakeUserManager ums=new FakeUserManager();
        FakePackageManager pm=new FakePackageManager();
        ums.put(FakeUser.cloneUser(998,1001));
        ums.put(FakeUser.cloneUser(997,1002));
        ums.pollsBeforeGone.put(997,3);
        pm.put(998,"com.facebook.aura",ApplicationInfo.FLAG_INSTALLED);
        // Backing store simulating CloneRegistry on disk, with a lock flag tracking when RegistryGate is held.
        Properties store=new Properties();
        store.setProperty("space.998","1001");
        store.setProperty("app.998.com.facebook.aura","1001");
        store.setProperty("label.998.com.facebook.aura","OldName");
        store.setProperty("space.997","1002");
        store.setProperty("app.997.com.gone.app","1002");

        boolean[] lockHeld={false};
        boolean[] concurrentRenameRan={false};
        ProfileReset.RegistryGate gate=update->{
            check(!lockHeld[0],"re-entrant gate entry");
            lockHeld[0]=true;
            try{
                Properties fresh=new Properties();
                fresh.putAll(store);
                update.apply(fresh);
            }finally{lockHeld[0]=false;}
        };
        ProfileReset.Writer writer=props->{
            check(lockHeld[0],"registry write must occur inside RegistryGate");
            store.clear();
            store.putAll(props);
        };
        ProfileReset.Sleeper sleeper=ms->{
            // While pruneEmpty sleeps waiting on slow removeUser(997), lock MUST be released so a concurrent rename succeeds!
            check(!lockHeld[0],"registry lock must NOT be held during removeUser polling sleep");
            if(!concurrentRenameRan[0]){
                concurrentRenameRan[0]=true;
                try{
                    gate.run(p->{
                        CloneSlots.setLabel(p,998,"com.facebook.aura","InstantNewName");
                        writer.write(p);
                    });
                }catch(Exception e){throw new RuntimeException(e);}
            }
        };

        ProfileReset.PruneResult r=ProfileReset.pruneEmpty(ums,pm,5,0,sleeper,gate,writer);
        check(concurrentRenameRan[0],"concurrent rename must run during pruneEmpty removeUser wait");
        check(r.removedSpaces==1&&r.prunedKeys==0,"997 removed cleanly, got spaces="+r.removedSpaces+" keys="+r.prunedKeys);
        check(!ums.users.containsKey(997)&&!store.containsKey("space.997")&&!store.containsKey("app.997.com.gone.app"),"997 forgotten");
        // Concurrent rename performed during removeUser wait MUST survive pruneEmpty's final writes!
        check("InstantNewName".equals(store.getProperty("label.998.com.facebook.aura")),
              "concurrent rename must not be clobbered by pruneEmpty: "+store.getProperty("label.998.com.facebook.aura"));

        // Same invariant for reclaimAfterExternalUninstall (external desktop uninstall slow removeUser wait).
        ums.put(FakeUser.cloneUser(996,1003));
        ums.pollsBeforeGone.put(996,4);
        store.setProperty("space.996","1003");
        store.setProperty("app.996.com.example.gone","1003");
        store.setProperty("label.996.com.example.gone","Gone");
        boolean[] secondRenameRan={false};
        ProfileReset.Sleeper sleeper2=ms->{
            check(!lockHeld[0],"registry lock must NOT be held during external reclaim removeUser polling");
            if(!secondRenameRan[0]){
                secondRenameRan[0]=true;
                try{
                    gate.run(p->{
                        CloneSlots.setLabel(p,998,"com.facebook.aura","SecondRename");
                        writer.write(p);
                    });
                }catch(Exception e){throw new RuntimeException(e);}
            }
        };
        check(ProfileBackend.reclaimAfterExternalUninstall(ums,pm,996,"com.example.gone",5,0,sleeper2,gate,writer),"996 reclaimed");
        check(secondRenameRan[0]&&!ums.users.containsKey(996)&&!store.containsKey("space.996"),"996 removed without blocking rename");
        check("SecondRename".equals(store.getProperty("label.998.com.facebook.aura")),
              "concurrent rename must survive external reclaim: "+store.getProperty("label.998.com.facebook.aura"));
    }

    public static void main(String[] args)throws Exception{
        testNormalAndStockAbsent();
        testPartialAndPendingCleanup();
        testSafetyAndPartialFailureContinuation();
        testStaleOnlyPlan();
        testModuleAppRemoval();
        testHealthGatingForCleanup();
        testPruneEmptyAndStaleResiduals();
        testAutoReclaimOnRemoveAndExternalUninstall();
        testPruneAndReclaimDoNotHoldLockDuringSlowRemoval();
        System.out.println("PASS: ProfileReset planning/partial/pending/safety/stale/prune cleanup, lock-free reclaim, module app removal and cleanup health gating");
    }
}
