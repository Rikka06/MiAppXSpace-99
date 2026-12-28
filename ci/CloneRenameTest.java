package io.github.isxlan0.miappxspace;

import java.util.*;

public final class CloneRenameTest {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args){
        // Sanitization: control chars, tabs, newlines, trimming, UTF-8 preservation
        check(CloneSlots.sanitizeLabel(null).isEmpty(),"null sanitizes to empty");
        check(CloneSlots.sanitizeLabel("  \t\r\n  ").isEmpty(),"whitespace/control sanitizes to empty");
        check("工作 微信 🚀".equals(CloneSlots.sanitizeLabel("  工作\t微信\n🚀\r ")),"control chars replaced and trimmed");
        check("A B".equals(CloneSlots.sanitizeLabel("A\u0000B")),"NUL stripped to space");

        // Validation bounds
        check(CloneSlots.validateLabel("   ").isEmpty(),"blank clears custom label");
        String maxAscii="a".repeat(CloneSlots.MAX_LABEL_CHARS);
        check(maxAscii.equals(CloneSlots.validateLabel(maxAscii)),"max 64 ASCII chars accepted");
        boolean rejectedLong=false;
        try{CloneSlots.validateLabel("a".repeat(CloneSlots.MAX_LABEL_CHARS+1));}
        catch(IllegalArgumentException expected){rejectedLong=true;}
        check(rejectedLong,"65 chars must be rejected");
        boolean rejectedBytes=false;
        try{CloneSlots.validateLabel("🚀".repeat(CloneSlots.MAX_LABEL_BYTES/4));}
        catch(IllegalArgumentException expected){rejectedBytes=true;}
        check(rejectedBytes,"UTF-8 byte limit must be enforced");

        // Properties storage, fallback, ownership filtering, cleanup
        Properties p=new Properties();
        p.setProperty("space.998","1001");
        p.setProperty("space.900","1099");
        CloneSlots.setLabel(p,999,"com.tencent.mm","  主号\t微信 ");
        CloneSlots.setLabel(p,998,"com.tencent.mm","工作微信");
        CloneSlots.setLabel(p,900,"com.tencent.mm","测试101");
        check("主号 微信".equals(p.getProperty("label.999.com.tencent.mm")),"stock label stored sanitized");
        check("工作微信".equals(CloneSlots.label("微信",998,p,"com.tencent.mm")),"custom label resolves for module clone");
        check("主号 微信".equals(CloneSlots.label("微信",999,p,"com.tencent.mm")),"custom label resolves for stock clone");
        check("测试101".equals(CloneSlots.label("微信",900,p,"com.tencent.mm")),"custom label resolves for slot 900");
        check("微信4".equals(CloneSlots.label("微信",997,p,"com.tencent.mm")),"unset clone falls back to base+(1001-id)");
        check("微信".equals(CloneSlots.label("微信",999)),"stock 999 default has no numeric suffix");
        check("微信（系统分身）".equals(CloneSlots.pickerLabel("微信",999,Collections.emptyMap())),"unrenamed stock 999 is distinguishable in picker");
        check("主号 微信".equals(CloneSlots.pickerLabel("微信",999,Collections.singletonMap(999,"主号 微信"))),"renamed stock 999 uses custom name in picker");
        check("微信".equals(CloneSlots.pickerLabel("微信",0,Collections.emptyMap())),"owner 0 stays plain in picker");
        check("微信3".equals(CloneSlots.pickerLabel("微信",998,Collections.emptyMap())),"module clone 998 keeps 3 in picker");
        check("微信3".equals(CloneSlots.label("微信",998)),"module clones start numbering at 3");
        check("微信".equals(CloneSlots.label("微信",0,p,"com.tencent.mm")),"owner 0 uses base label");

        // Bogus owner/orphaned/oversized entries in properties are ignored safely
        p.setProperty("label.0.com.tencent.mm","非法主应用");
        p.setProperty("label.995.com.tencent.mm","已删空间残留");
        p.setProperty("label.998.com.other.oversized","x".repeat(4096));
        check("微信".equals(CloneSlots.label("微信",0,p,"com.tencent.mm")),"owner 0 never overridden");
        check("微信".equals(CloneSlots.label("微信",0,"非法主应用")),"explicit custom string never overrides owner 0");
        check("微信6".equals(CloneSlots.label("微信",995,p,"com.tencent.mm")),"orphaned space label ignored");
        check("Other3".equals(CloneSlots.label("Other",998,p,"com.other.oversized")),"oversized >=4096 property ignored");

        // Package label map + RPC parse roundtrip
        Map<Integer,String> mm=CloneSlots.labelsForPackage(p,"com.tencent.mm");
        check(mm.size()==3&&"工作微信".equals(mm.get(998))&&"主号 微信".equals(mm.get(999))&&"测试101".equals(mm.get(900)),"package map filters valid clones");
        Map<Integer,String> parsed=CloneSlots.parseLabels(new int[]{0,998,999,997},new String[]{"忽略","工作\t号","主号","   "});
        check(!parsed.containsKey(0)&&!parsed.containsKey(997)&&"工作 号".equals(parsed.get(998))&&"主号".equals(parsed.get(999)),"parseLabels filters owner and blank");
        check("工作 号".equals(CloneSlots.label("微信",998,parsed)),"map overload resolves custom");
        check("微信4".equals(CloneSlots.label("微信",997,parsed)),"map overload falls back");

        // LauncherTitles TSV merge
        TreeMap<String,String> tsv=new TreeMap<>();
        tsv.put("com.tencent.mm","微信");
        p.setProperty("label.998.badpkg","无效包名");
        p.setProperty("label.abc.com.tencent.mm","无效ID");
        int added=LauncherTitles.appendCustomLabels(tsv,p);
        check(added==3,"only valid owned custom labels appended: "+added);
        check("微信".equals(tsv.get("com.tencent.mm")),"owner label untouched");
        check("主号 微信".equals(tsv.get("999:com.tencent.mm")),"stock custom TSV key");
        check("工作微信".equals(tsv.get("998:com.tencent.mm")),"module custom TSV key");
        check("测试101".equals(tsv.get("900:com.tencent.mm")),"slot 900 custom TSV key");
        check(!tsv.containsKey("995:com.tencent.mm")&&!tsv.containsKey("0:com.tencent.mm")&&!tsv.containsKey("998:badpkg"),"invalid/orphaned TSV entries excluded");

        // Clearing single label and removing all labels for a user
        CloneSlots.setLabel(p,998,"com.tencent.mm","   ");
        check(!p.containsKey("label.998.com.tencent.mm"),"empty rename removes property");
        check("微信3".equals(CloneSlots.label("微信",998,p,"com.tencent.mm")),"cleared label reverts to default");
        CloneSlots.setLabel(p,998,"com.tencent.mm","A");
        CloneSlots.setLabel(p,998,"com.sina.weibo","B");
        CloneSlots.removeLabel(p,998,"com.tencent.mm");
        check(!p.containsKey("label.998.com.tencent.mm")&&"B".equals(p.getProperty("label.998.com.sina.weibo")),"removeLabel removes only target pkg");
        CloneSlots.removeLabelsForUser(p,998);
        check(!p.containsKey("label.998.com.sina.weibo")&&"主号 微信".equals(p.getProperty("label.999.com.tencent.mm")),"removeLabelsForUser removes only target user");

        // Long-press manage shortcut IDs, icon lookup candidates, and embedded PNG icon
        check("管理分身".equals(ShortcutRenameHooks.LABEL),"shortcut menu label");
        check("miapp_manage:999".equals(ShortcutRenameHooks.shortcutId(999)),"stock shortcut id");
        check("miapp_manage:998".equals(ShortcutRenameHooks.shortcutId(998)),"module shortcut id");
        check("miapp_manage:900".equals(ShortcutRenameHooks.shortcutId(900)),"min clone shortcut id");
        for(int invalid:new int[]{-1,0,10,899,1000}){
            boolean rejected=false;
            try{ShortcutRenameHooks.shortcutId(invalid);}catch(IllegalArgumentException expected){rejected=true;}
            check(rejected,"shortcutId must reject "+invalid);
        }
        check(ShortcutRenameHooks.parseShortcutUser("miapp_manage:999")==999,"parse stock 999");
        check(ShortcutRenameHooks.parseShortcutUser("miapp_manage:998")==998,"parse module 998");
        check(ShortcutRenameHooks.parseShortcutUser("miapp_manage:900")==900,"parse min 900");
        for(String bad:new String[]{null,"","miapp_manage:","miapp_manage:0","miapp_manage:899","miapp_manage:1000","miapp_manage:-999","miapp_manage:+999","miapp_manage:abc","miapp_manage:999 ","miapp_manage:99999999999","miapp_rename:999"}){
            check(ShortcutRenameHooks.parseShortcutUser(bad)==-1,"parseShortcutUser must reject "+bad);
        }
        Properties cp=new Properties();
        cp.setProperty("space.998","1001");
        cp.setProperty("app.998.com.tencent.mm","1001");
        cp.setProperty("app.995.com.tencent.mm","1004"); // orphaned without space.995
        cp.setProperty("app.998.com.other.app","1001");
        Set<Integer> candidates=ShortcutRenameHooks.candidateCloneIds("com.tencent.mm",cp,Collections.singleton(997));
        check(candidates.contains(999)&&candidates.contains(998)&&candidates.contains(997)&&!candidates.contains(995),"candidateCloneIds includes 999, owned app entries, and recent");
        byte[] png=ShortcutRenameHooks.iconPng();
        check(png.length>33&&png.length<4096,"PNG size within pipe budget: "+png.length);
        byte[] sig=new byte[]{(byte)0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A};
        for(int i=0;i<sig.length;i++)check(png[i]==sig[i],"PNG magic byte "+i);
        check(png[12]=='I'&&png[13]=='H'&&png[14]=='D'&&png[15]=='R',"PNG IHDR chunk");
        int w=((png[16]&0xff)<<24)|((png[17]&0xff)<<16)|((png[18]&0xff)<<8)|(png[19]&0xff);
        int h=((png[20]&0xff)<<24)|((png[21]&0xff)<<16)|((png[22]&0xff)<<8)|(png[23]&0xff);
        check(w==72&&h==72,"PNG dimensions 72x72: "+w+"x"+h);
        check(png[png.length-8]=='I'&&png[png.length-7]=='E'&&png[png.length-6]=='N'&&png[png.length-5]=='D',"PNG IEND chunk");

        System.out.println("PASS: custom label sanitization, bounds, storage, fallback, TSV export, cleanup, and manage shortcut");
    }
}
