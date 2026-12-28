// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.content.Context;
import android.content.pm.*;
import android.os.*;
import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Publishes owner and custom labels for native Runtime DTOs without touching launcher DB. */
final class LauncherTitles {
    static final File DIRECTORY=new File("/data/user_de/0/com.miui.home/files");
    static final File LABELS=new File(DIRECTORY,"miapp-owner-labels.tsv");
    static final File CUSTOM_LABELS=new File(DIRECTORY,"miapp-custom-labels.tsv");
    static final File REGISTRY_CUSTOM_LABELS=new File(Registry.DIR,"custom-labels.tsv");
    static final File TITLES_SYNCED=new File(Registry.DIR,"titles.synced");
    static int refresh()throws Exception{
        if(android.os.Process.myUid()!=0)throw new SecurityException("Root required for owner labels");
        if(Looper.myLooper()==null)Looper.prepare();
        Object thread=Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        Context context=(Context)Reflect.call(thread,"getSystemContext");
        PackageManager pm=context.getPackageManager();
        int homeUid=pm.getApplicationInfo("com.miui.home",0).uid;
        TreeMap<String,String> labels=new TreeMap<>();
        for(ApplicationInfo app:pm.getInstalledApplications(0)){
            CharSequence label=app.loadLabel(pm);if(label==null)continue;
            String safe=label.toString().replace('\t',' ').replace('\r',' ').replace('\n',' ');
            if(!safe.isEmpty()&&safe.getBytes(StandardCharsets.UTF_8).length<4096)labels.put(app.packageName,safe);
        }
        if(labels.isEmpty())throw new IOException("No owner labels resolved");
        Properties clones=CloneRegistry.read();
        TreeMap<String,String> custom=new TreeMap<>();
        int customCount=appendCustomLabels(custom,clones);
        if(!DIRECTORY.isDirectory())throw new IOException("Launcher files directory unavailable");
        writeLauncherTsv(LABELS,"miapp-labels-",labels,homeUid);
        writeLauncherTsv(CUSTOM_LABELS,"miapp-custom-labels-",custom,homeUid);
        syncRegistryCustomLabels(clones);
        System.out.println("Published "+labels.size()+" owner labels and "+customCount+" custom labels for Runtime desktop");
        return labels.size()+customCount;
    }
    private static byte[] formatTsv(Map<String,String> entries){
        StringBuilder sb=new StringBuilder();
        for(Map.Entry<String,String> entry:entries.entrySet())
            sb.append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
    private static void writeLauncherTsv(File target,String prefix,Map<String,String> entries,int homeUid)throws Exception{
        File temp=File.createTempFile(prefix,".tmp",DIRECTORY);
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){out.write(formatTsv(entries));out.getFD().sync();}
            Os.chown(temp.getPath(),homeUid,homeUid);Os.chmod(temp.getPath(),0600);
            Control.run("/system/bin/restorecon",temp.getPath());
            Os.rename(temp.getPath(),target.getPath());
        }finally{temp.delete();}
    }
    static void writeRegistryCustomLabels(Properties clones)throws Exception{
        TreeMap<String,String> custom=new TreeMap<>();
        appendCustomLabels(custom,clones);
        writeRegistryCustomLabels(REGISTRY_CUSTOM_LABELS,formatTsv(custom));
    }
    private static void syncRegistryCustomLabels(Properties clones)throws Exception{
        TreeMap<String,String> custom=new TreeMap<>();
        appendCustomLabels(custom,clones);
        byte[] content=formatTsv(custom);
        if(REGISTRY_CUSTOM_LABELS.isFile()&&Arrays.equals(readBytes(REGISTRY_CUSTOM_LABELS),content))return;
        writeRegistryCustomLabels(REGISTRY_CUSTOM_LABELS,content);
    }
    private static void writeRegistryCustomLabels(File target,byte[] content)throws Exception{
        // Plain UTF-8 user:pkg\tlabel TSV lets service.sh publish without Java .properties unescaping.
        File parent=target.getParentFile();
        if(parent!=null)parent.mkdirs();
        File temp=new File(parent,target.getName()+".new");
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){out.write(content);out.getFD().sync();}
            Os.chmod(temp.getPath(),0644);
            if(android.os.Process.myUid()==0){
                Os.chown(temp.getPath(),0,1000);
                Control.run("/system/bin/restorecon",temp.getPath());
            }
            Os.rename(temp.getPath(),target.getPath());
        }finally{temp.delete();}
    }
    private static byte[] readBytes(File file)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(FileInputStream in=new FileInputStream(file)){
            byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1)out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    static int appendCustomLabels(Map<String,String> labels,Properties clones){
        if(clones==null)return 0;
        int added=0;
        for(String key:new TreeSet<>(clones.stringPropertyNames())){
            if(!key.startsWith("label."))continue;
            int dot=key.indexOf('.',6);
            if(dot<=6||dot>=key.length()-1)continue;
            int id;
            try{id=Integer.parseInt(key.substring(6,dot));}catch(NumberFormatException ignored){continue;}
            if(id!=CloneSlots.STOCK&&!CloneRegistry.extra(id,clones))continue;
            String pkg=key.substring(dot+1);
            if(!Registry.PACKAGE.matcher(pkg).matches())continue;
            String clean=CloneSlots.sanitizeLabel(clones.getProperty(key));
            if(!clean.isEmpty()&&clean.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<CloneSlots.MAX_TSV_LABEL_BYTES){
                labels.put(id+":"+pkg,clean);added++;
            }
        }
        return added;
    }
}
