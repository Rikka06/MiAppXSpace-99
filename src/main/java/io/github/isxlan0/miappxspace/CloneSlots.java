// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

/** Fixed identities; gaps never renumber another application's data. */
final class CloneSlots {
    static final int STOCK=999, MAX_MODULE_CLONES=99, MIN_ACTIVE=STOCK-MAX_MODULE_CLONES, MAX_CLONES=MAX_MODULE_CLONES+1;
    // Module-managed slots start at 998 (slot 3); 999 (slot 2) belongs solely to the stock toggle.
    static final int[] USERS=users();
    private static int[] users(){int[] out=new int[MAX_MODULE_CLONES];for(int i=0;i<MAX_MODULE_CLONES;i++)out[i]=STOCK-1-i;return out;}
    static boolean contains(int[] ids,int target){for(int id:ids)if(id==target)return true;return false;}
    static int count(int[] ids){int count=0;for(int id:ids)if(id!=0)count++;return count;}
    static boolean allowed(int id){return id>=MIN_ACTIVE&&id<STOCK;}
    static void requireCreate(int[] ids,int id){
        if(!allowed(id))throw new IllegalArgumentException("应用分身只能创建模块槽位 998.."+MIN_ACTIVE+"（系统分身 999 请使用顶部开关）。");
        if(contains(ids,id))throw new IllegalStateException("应用"+(1001-id)+"（空间 "+id+"）已存在，未自动顺延。");
    }
    static String label(CharSequence base,int id){return base.toString()+(id==0?"":Integer.toString(1001-id));}
    static String description(int id){return id==0?"主应用":id==STOCK?"系统分身":"分身 "+(1000-id);}
}
