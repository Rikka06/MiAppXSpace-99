// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Manager description: normal unless a current report contains an actual error. */
final class ModuleHealth {
    static final String NORMAL="✓ 正常运行中";
    static final String DESCRIPTION="额外增加系统分身数量，最多支持 100 个分身（系统 1 个 + 模块 99 个）| by RikkaX | GitHub: Rikka06/MiAppXSpace-99";
    private static final String[] SYSTEM_LIBS={
        "libhyper_os_security_public.so",
        "libhyper_os_bundle_public.so",
        "libhyper_os_bundle_private.dylib.so"
    };
    static String sha256(File file)throws Exception {
        java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1)digest.update(buf,0,n);
        }
        StringBuilder out=new StringBuilder(64);
        for(byte b:digest.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    static String nativeOverlayIssue(File module,File systemLibDir) {
        // Hash the actual opened files so NoMount/VFS redirection is verified accurately without /proc/mounts.
        File inputsFile=new File(module,"system-inputs.sha256");
        if(!inputsFile.isFile())return "系统库校验缺失：未找到 system-inputs.sha256";
        List<String> lines;
        try { lines=Files.readAllLines(inputsFile.toPath(),StandardCharsets.UTF_8); }
        catch(IOException error){ return "系统库校验读取失败："+error.getMessage(); }
        if(lines.size()<SYSTEM_LIBS.length)return "系统库校验格式异常：system-inputs.sha256 行数不足";
        for(int i=0;i<SYSTEM_LIBS.length;i++) {
            String name=SYSTEM_LIBS[i],original=lines.get(i).trim();
            File active=new File(systemLibDir,name),staged=new File(module,"system/system_ext/lib64/"+name);
            if(!active.isFile())return "系统库缺失："+name;
            try {
                String actual=sha256(active);
                if(actual.equals(original))return "系统库未生效："+name+" 仍为原厂库（缺少元模块或规则未生效）";
                if(staged.isFile()&&!actual.equals(sha256(staged)))return "系统库未同步："+name+" 与模块文件不一致，请重启生效";
            }catch(Exception error){ return "系统库读取失败："+name+" "+error.getMessage(); }
        }
        return "";
    }
    static final File DESKTOP_STATUS_DE=new File("/data/user_de/0/com.miui.home/files/miapp-native.status");
    static final File DESKTOP_STATUS_CE=new File("/data/user/0/com.miui.home/files/miapp-native.status");
    static String desktopStatusIssue(File statusFile,Properties desktop) {
        if(!statusFile.isFile())return "桌面原生状态缺失：miapp-native.status 未生成（元模块未生效或桌面未重启）";
        if(desktop.isEmpty())return "桌面原生状态未更新：当前启动/版本未生成 miapp-native.status";
        String state=desktop.getProperty("state","");
        if(!"ready".equals(state)&&!"starting".equals(state)&&!"error".equals(state))
            return "桌面原生状态异常："+state;
        return launcherIssue(desktop);
    }
    static String desktopStatus(File primaryFile,File legacyFile,String boot,String build) {
        Properties desktop=currentReport(primaryFile,boot,build);
        if(!desktop.isEmpty())return desktopStatusIssue(primaryFile,desktop);
        Properties legacy=currentReport(legacyFile,boot,build);
        if(!legacy.isEmpty())return desktopStatusIssue(legacyFile,legacy);
        return desktopStatusIssue(primaryFile.isFile()?primaryFile:legacyFile,desktop);
    }
    static String evaluate(Properties hook,String nativeState,String nativeDetail,String launcher) {
        if("error".equals(nativeState))return "系统库异常："+nativeDetail;
        if("error".equals(hook.getProperty("state")))return "适配/Hook 异常："+hook.getProperty("detail","原因见 LSPosed 日志");
        String apps=appIssues(hook);
        if(!apps.isEmpty())return apps;
        if(!launcher.isEmpty())return launcher;
        return NORMAL;
    }
    static boolean live(Properties p,String boot)throws Exception {
        int pid=Integer.parseInt(p.getProperty("pid","0"));
        if(pid<=0)return false;
        return HealthFiles.sameProcess(p,boot,HealthFiles.startTime(pid),pid)&&HealthFiles.read(new File("/proc/"+pid+"/cmdline")).split("\u0000",2)[0].equals("system_server");
    }
    static String appIssues(Properties p) {
        for(String key:new TreeSet<>(p.stringPropertyNames()))if(key.startsWith("app.")&&key.endsWith(".state")) {
            String prefix=key.substring(0,key.length()-5),name=prefix.substring(4,prefix.length()-1);
            if("error".equals(p.getProperty(key)))return "应用 Hook 异常："+name+" "+p.getProperty(prefix+"detail","");
        }
        return "";
    }
    static Properties currentReport(File file,String boot,String build) {
        try {
            Properties p=HealthFiles.load(file);
            // Ignore old reports; their absence never delays a normal status.
            if(boot.equals(p.getProperty("boot"))&&(build==null||build.equals(p.getProperty("build"))))return p;
        }catch(IOException ignored){}
        return new Properties();
    }
    static String launcherIssue(Properties status) {
        if(!"error".equals(status.getProperty("state")))return "";
        // Check identity only for a reported failure, so a dead desktop's error
        // cannot survive its restart. No PID/mapping/readiness polling is needed.
        try {
            int pid=Integer.parseInt(status.getProperty("pid","0"));
            if(pid>0&&status.getProperty("start","").equals(HealthFiles.startTime(pid)))
                return "桌面原生异常："+status.getProperty("detail","请查看 MiAppDartBadge 日志");
        }catch(Exception ignored){}
        return "";
    }
    static void update(File module)throws Exception {
        String build=HealthFiles.read(new File(module,"build-id")),boot=HealthFiles.bootId();
        Properties hook=currentReport(new File(Registry.DIR,"hook.status"),boot,build);
        if("error".equals(hook.getProperty("state"))||!appIssues(hook).isEmpty())try {
            if(!live(hook,boot))hook=new Properties();
        }catch(Exception ignored){hook=new Properties();}
        Properties nativeStatus=currentReport(new File(module,"native-boot.status"),boot,null);
        String nativeState=nativeStatus.getProperty("state",""),nativeDetail=nativeStatus.getProperty("detail","");
        if(new File(module,"skip_mount").exists()){
            nativeState="error";nativeDetail="系统库挂载已跳过；查看 system-prepare.log";
        }
        String launcher=desktopStatus(DESKTOP_STATUS_DE,DESKTOP_STATUS_CE,boot,build);
        if(nativeState.isEmpty()||"ready".equals(nativeState)) {
            String overlay=nativeOverlayIssue(module,new File("/system_ext/lib64"));
            if(!overlay.isEmpty()){nativeState="error";nativeDetail=overlay;}
        }
        String message=evaluate(hook,nativeState,nativeDetail,launcher);
        if(new File(module,"disable").exists()||new File(module,"remove").exists())message="已禁用/待卸载：重启后生效";
        writeDescription(module,"["+HealthFiles.clean(message,230)+"] "+DESCRIPTION);
        System.out.println(message);
    }
    static void writeDescription(File module,String description)throws IOException {
        File file=new File(module,"module.prop");String source=HealthFiles.read(file);
        String updated=source.replaceAll("(?m)^description=.*$",java.util.regex.Matcher.quoteReplacement("description="+description))+"\n";
        if(updated.trim().equals(source))return;
        File temp=new File(module,"module.prop.health.tmp");Files.write(temp.toPath(),updated.getBytes(StandardCharsets.UTF_8));
        Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
}
