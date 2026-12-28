// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Fixed identities; gaps never renumber another application's data. */
final class CloneSlots {
    static final int STOCK=999, MAX_MODULE_CLONES=99, MIN_ACTIVE=STOCK-MAX_MODULE_CLONES, MAX_CLONES=MAX_MODULE_CLONES+1;
    static final int MAX_LABEL_CHARS=64, MAX_LABEL_BYTES=256, MAX_TSV_LABEL_BYTES=4096;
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
    static String labelKey(int id,String pkg){return "label."+id+"."+pkg;}
    static String sanitizeLabel(String raw){
        if(raw==null)return "";
        StringBuilder out=new StringBuilder(raw.length());
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i);
            out.append((c<0x20||c==0x7f)?' ':c);
        }
        return out.toString().trim();
    }
    static String validateLabel(String raw){
        String clean=sanitizeLabel(raw);
        if(clean.isEmpty())return "";
        if(clean.length()>MAX_LABEL_CHARS||clean.getBytes(StandardCharsets.UTF_8).length>=MAX_LABEL_BYTES)
            throw new IllegalArgumentException("自定义名称过长（最多 "+MAX_LABEL_CHARS+" 个字符）。");
        return clean;
    }
    static String customLabel(Properties p,int id,String pkg){
        if(p==null||pkg==null||(id!=STOCK&&!CloneRegistry.extra(id,p)))return null;
        String clean=sanitizeLabel(p.getProperty(labelKey(id,pkg)));
        if(clean.isEmpty()||clean.getBytes(StandardCharsets.UTF_8).length>=MAX_TSV_LABEL_BYTES)return null;
        return clean;
    }
    static Map<Integer,String> labelsForPackage(Properties p,String pkg){
        TreeMap<Integer,String> out=new TreeMap<>();
        if(p==null||pkg==null)return out;
        for(String key:p.stringPropertyNames()){
            if(!key.startsWith("label."))continue;
            int dot=key.indexOf('.',6);
            if(dot<=6||dot>=key.length()-1||!pkg.equals(key.substring(dot+1)))continue;
            int id;
            try{id=Integer.parseInt(key.substring(6,dot));}catch(NumberFormatException ignored){continue;}
            if(id!=STOCK&&!CloneRegistry.extra(id,p))continue;
            String clean=sanitizeLabel(p.getProperty(key));
            if(!clean.isEmpty()&&clean.getBytes(StandardCharsets.UTF_8).length<MAX_TSV_LABEL_BYTES)out.put(id,clean);
        }
        return out;
    }
    static Map<Integer,String> parseLabels(int[] ids,String[] names){
        HashMap<Integer,String> out=new HashMap<>();
        if(ids==null||names==null)return out;
        int n=Math.min(ids.length,names.length);
        for(int i=0;i<n;i++){
            if(ids[i]==0)continue;
            String clean=sanitizeLabel(names[i]);
            if(!clean.isEmpty()&&clean.getBytes(StandardCharsets.UTF_8).length<MAX_TSV_LABEL_BYTES)out.put(ids[i],clean);
        }
        return out;
    }
    static void setLabel(Properties p,int id,String pkg,String rawLabel){
        String clean=validateLabel(rawLabel),key=labelKey(id,pkg);
        if(clean.isEmpty())p.remove(key);else p.setProperty(key,clean);
    }
    static void removeLabel(Properties p,int id,String pkg){if(p!=null&&pkg!=null)p.remove(labelKey(id,pkg));}
    static void removeLabelsForUser(Properties p,int id){
        if(p==null)return;
        String prefix="label."+id+".";
        for(String key:new HashSet<>(p.stringPropertyNames()))if(key.startsWith(prefix))p.remove(key);
    }
    static String label(CharSequence base,int id){return base.toString()+(id==0||id==STOCK?"":Integer.toString(1001-id));}
    static String label(CharSequence base,int id,String custom){
        if(id!=0){
            String clean=sanitizeLabel(custom);
            if(!clean.isEmpty()&&clean.getBytes(StandardCharsets.UTF_8).length<MAX_TSV_LABEL_BYTES)return clean;
        }
        return label(base,id);
    }
    static String label(CharSequence base,int id,Map<Integer,String> customLabels){
        return label(base,id,customLabels==null?null:customLabels.get(id));
    }
    static String pickerLabel(CharSequence base,int id,Map<Integer,String> customLabels){
        String text=label(base,id,customLabels);
        return id==STOCK&&(customLabels==null||!customLabels.containsKey(STOCK))?text+"（系统分身）":text;
    }
    static String label(CharSequence base,int id,Properties p,String pkg){
        return label(base,id,customLabel(p,id,pkg));
    }
    static String description(int id){return id==0?"主应用":id==STOCK?"系统分身":"分身 "+(1000-id);}
}
