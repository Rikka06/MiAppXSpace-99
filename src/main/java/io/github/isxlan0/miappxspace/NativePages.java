// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import java.lang.reflect.*;
import java.util.*;


/** Builds on SecurityCore's own activity, MIUI preference cells and dropdowns. */
final class NativePages {
    static final String DETAIL="com.miui.xspace.ui.activity.XSpaceDefaultAppActivity", USER="io.github.isxlan0.miappxspace.instance_user", STOCK="io.github.isxlan0.miappxspace.stock_enable";
    private static final Set<String> creating=Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    static Map<Integer,String> labels(String pkg){
        if(pkg==null)return Collections.emptyMap();
        try{
            Bundle result=ProfileRpc.call("labels",pkg,-1);
            return CloneSlots.parseLabels(result.getIntArray("ids"),result.getStringArray("names"));
        }catch(Exception e){
            android.util.Log.w(ProfileHook.TAG,"Clone labels unavailable for "+pkg,e);
            return Collections.emptyMap();
        }
    }
    static Bundle rename(String pkg,int user,String name)throws Exception{
        android.os.IBinder service=(android.os.IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"user");
        android.os.Parcel in=android.os.Parcel.obtain(),out=android.os.Parcel.obtain();
        try{
            in.writeInterfaceToken(ProfileRpc.TOKEN);in.writeString("rename");in.writeString(pkg);in.writeInt(user);in.writeString(name==null?"":name);
            if(!service.transact(ProfileRpc.TRANSACTION,in,out,0))throw new IllegalStateException("XSpace system extension unavailable; reboot required");
            out.readException();Bundle result=out.readBundle(NativePages.class.getClassLoader());
            if(result==null||result.containsKey("error"))throw new IllegalStateException(result==null?"Empty system reply":result.getString("error"));
            return result;
        }finally{in.recycle();out.recycle();}
    }
    static void open(Context context,String pkg,int user){
        Intent intent=new Intent().setClassName("com.miui.securitycore",DETAIL).putExtra("package_name",pkg);
        if(user>=0)intent.putExtra(USER,user);
        context.startActivity(intent);
    }
    static void install(ClassLoader loader){
        Hooks.hookMethod(JavaBindings.method("ui.detail.create"),new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{if(!m.hasThrowable())setup(m.thisObject);}
        });
        Hooks.hookMethod(JavaBindings.method("ui.detail.resume"),new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{if(HookReflect.getAdditionalInstanceField(m.thisObject,"miapp.page")!=null)refresh(m.thisObject);}
        });
        Hooks.hookMethod(JavaBindings.method("contract.detail.activity"),new HookCallback(){
            @Override protected void afterHookedMethod(Param m){
                Activity activity=(Activity)m.thisObject;
                if(activity.getIntent().hasExtra(USER)){
                    int id=activity.getIntent().getIntExtra(USER,-1);
                    String pkg=activity.getIntent().getStringExtra("package_name");
                    Object caller=Reflect.optional(activity,"getLaunchedFromUid");
                    // Only system_server (launcher shortcut) or SecurityCore itself may open a direct clone page.
                    if(!Integer.valueOf(android.os.Process.SYSTEM_UID).equals(caller)
                            ||pkg==null||!Registry.PACKAGE.matcher(pkg).matches()
                            ||!ShortcutRenameHooks.isCloneSlot(id)){
                        android.util.Log.w(ProfileHook.TAG,"Refused direct clone detail launch uid="+caller+" pkg="+pkg+" user="+id);
                        activity.finish();
                        return;
                    }
                    activity.setTitle("分身管理");
                    android.widget.TextView title=(android.widget.TextView)activity.findViewById(JavaBindings.resource("id/name"));
                    if(title!=null)title.setText(CloneSlots.label(title.getText(),id,labels(pkg)));
                }
                if(activity.getIntent().hasExtra(STOCK))try{
                    if(!Integer.valueOf(0).equals(Reflect.call(activity,"getLaunchedFromUid")))throw new SecurityException("仅 root 命令可调用系统分身创建入口。");
                    activity.getIntent().removeExtra(STOCK);
                    String pkg=activity.getIntent().getStringExtra("package_name");
                    SecurityUi.async(activity,"正在创建系统分身…",()->StockClone.change(activity,pkg,true),activity::finish);
                }catch(Exception e){SecurityUi.message(activity,e);}
            }
        });
    }
    static Object pref(Context c,String type,String key,String title)throws Exception{
        Class<?> cls=HookReflect.findClass(type,c.getClassLoader());Object value;
        try{value=cls.getConstructor(Context.class).newInstance(c);}
        catch(NoSuchMethodException missing){value=cls.getConstructor(Context.class,android.util.AttributeSet.class).newInstance(c,null);}
        Reflect.call(value,"setKey",key);Reflect.call(value,"setTitle",title);Reflect.call(value,"setPersistent",false);return value;
    }
    interface Change{boolean run(Object value)throws Exception;}
    static void listener(Object pref,String setter,Change change)throws Exception{
        Method found=null;for(Method method:pref.getClass().getMethods())if(method.getName().equals(setter)){found=method;break;}
        if(found==null)throw new NoSuchMethodException(setter);
        Class<?> type=found.getParameterTypes()[0];
        Object proxy=Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(object,method,args)->{
            if(method.getName().equals("toString"))return "MiApp native preference listener";
            if(method.getName().equals("hashCode"))return System.identityHashCode(object);
            if(method.getName().equals("equals"))return object==args[0];
            try{return change.run(args.length>1?args[1]:args[0]);}catch(Exception e){SecurityUi.message((Context)Reflect.call(pref,"getContext"),e);return false;}
        });
        found.invoke(pref,proxy);
    }
    static void setup(Object fragment)throws Exception{
        Context c=(Context)Reflect.call(fragment,"getContext");Activity activity=(Activity)Reflect.call(fragment,"getActivity");
        if(activity==null||!SecurityUi.valid(activity))return;
        String pkg=activity.getIntent().getStringExtra("package_name");if(pkg==null)return;
        Object screen=Reflect.call(fragment,"getPreferenceScreen");
        Object checkbox=Reflect.call(fragment,"findPreference","checkbox"),personal=Reflect.call(fragment,"findPreference","xspace_setting");
        int selected=activity.getIntent().getIntExtra(USER,-1);
        if(selected>=0){JavaBindings.call("pref.clear",screen);}
        else{
            Reflect.call(checkbox,"setTitle","系统分身");Reflect.call(checkbox,"setSummary","使用系统自带分身");
            Reflect.call(checkbox,"setOrder",0);Reflect.call(personal,"setOrder",5);
        }
        Object category=pref(c,"miuix.preference.PreferenceCategory","miapp.instances",selected<0?"应用分身":"");
        Reflect.call(category,"setOrder",10);JavaBindings.call("pref.add",screen,category);
        HookReflect.setAdditionalInstanceField(fragment,"miapp.page",category);
        if(selected>=0){
            Object danger=pref(c,"miuix.preference.PreferenceCategory","miapp.danger","");
            Reflect.call(danger,"setOrder",20);JavaBindings.call("pref.add",screen,danger);
            HookReflect.setAdditionalInstanceField(fragment,"miapp.danger",danger);
        }
        if(selected<0){
            Object note=pref(c,"miuix.preference.PreferenceCategory","miapp.limit","最多支持 "+CloneSlots.MAX_CLONES+" 个分身");Reflect.call(note,"setOrder",11);JavaBindings.call("pref.add",screen,note);
            Object stockRename=pref(c,"miuix.preference.TextPreference","miapp.stock.rename","系统分身名称");
            Reflect.call(stockRename,"setOrder",0);
            JavaBindings.call("pref.add",personal,stockRename);HookReflect.setAdditionalInstanceField(fragment,"miapp.stock.rename",stockRename);
            Object defaults=pref(c,"miuix.preference.DropDownPreference","miapp.default","默认打开应用");
            Reflect.call(defaults,"setOrder",1);
            JavaBindings.call("pref.add",personal,defaults);HookReflect.setAdditionalInstanceField(fragment,"miapp.default",defaults);
            // Preserve WeChat/QQ's native payment/login/share rows; unknown apps use a general default row.
            for(String field:new String[]{"d","e","f"}){
                Object row=JavaBindings.get("detail."+field,fragment);String key=(String)Reflect.call(row,"getKey");
                if(key.equals("send")||key.equals("login")||key.equals("open"))Reflect.call(row,"setVisible",false);
            }
            if(!pkg.equals("com.tencent.mm"))Reflect.call(JavaBindings.get("detail.g",fragment),"setVisible",false);
        }
        refresh(fragment);
    }
    static void dropdown(Object fragment,Object row,String resolverKey,int[] ids,CharSequence label,Map<Integer,String> customLabels)throws Exception{
        Context c=(Context)Reflect.call(fragment,"getContext");Activity activity=(Activity)Reflect.call(fragment,"getActivity");String pkg=activity.getIntent().getStringExtra("package_name");
        SharedPreferences prefs=c.getSharedPreferences("miapp_xspace_defaults",0);String savedKey=pkg+"|"+resolverKey;
        boolean custom="*".equals(resolverKey)&&ResolverDefaults.hasOverrides(prefs.getAll(),pkg);
        String[] entries=new String[ids.length+1+(custom?1:0)],values=new String[entries.length];entries[0]="每次询问";values[0]="-1";
        for(int i=0;i<ids.length;i++){
            entries[i+1]=CloneSlots.pickerLabel(label,ids[i],customLabels);values[i+1]=Integer.toString(ids[i]);
        }
        if(custom){entries[entries.length-1]="按已记住的选择";values[values.length-1]=Integer.toString(ResolverDefaults.CUSTOM);}
        JavaBindings.call("dropdown.entries",row,(Object)entries);JavaBindings.call("dropdown.values",row,(Object)values);
        JavaBindings.set("dropdown.field",row,values);
        int saved=prefs.getInt(savedKey,-1);
        if(saved>=0&&!CloneSlots.contains(ids,saved)){prefs.edit().remove(savedKey).apply();saved=-1;}
        JavaBindings.call("dropdown.select",row,Integer.toString(custom?ResolverDefaults.CUSTOM:saved));Reflect.call(row,"setEnabled",ids.length>1);
        listener(row,"setOnPreferenceChangeListener",value->{
            int user=Integer.parseInt(value.toString());
            if(user==ResolverDefaults.CUSTOM)return false;
            SharedPreferences.Editor edit=prefs.edit();
            // Changing the package-wide choice also resets remembered per-activity choices.
            if("*".equals(resolverKey))for(String key:prefs.getAll().keySet())if(key.startsWith(pkg+"|"))edit.remove(key);
            edit.putInt(savedKey,user).apply();
            Class<?> settings=HookReflect.findClass("android.provider.MiuiSettings$XSpace",c.getClassLoader());
            HookReflect.callStaticMethod(settings,"setAskType",c,resolverKey,user==0?1:user==999?2:0);
            return true;
        });
    }
    static android.graphics.Bitmap appIconBitmap(Context c,String pkg)throws Exception{
        android.graphics.drawable.Drawable icon=c.getPackageManager().getApplicationIcon(pkg);
        int size=c.getResources().getDimensionPixelSize(JavaBindings.resource("dimen/xspace_resolve_app_icon_size"));
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,size,size);icon.draw(new android.graphics.Canvas(bitmap));
        return bitmap;
    }
    static int destructiveColor(Context c){
        boolean night=(c.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int id=c.getResources().getIdentifier(night?"miuix_color_red_dark_primary_default":"miuix_color_red_light_primary_default","color",c.getPackageName());
        return id!=0?c.getColor(id):(night?0xFFE84242:0xFFF22424);
    }
    static Object destructivePref(Context c,String key,String title)throws Exception{
        Object value=pref(c,"miuix.preference.TextButtonPreference",key,title);
        // TextButtonPreference binds its single declared int field to the title TextView color.
        for(Field f:value.getClass().getDeclaredFields())if(f.getType()==int.class&&!Modifier.isStatic(f.getModifiers())){
            f.setAccessible(true);f.setInt(value,destructiveColor(c));break;
        }
        return value;
    }
    static Object miuixAlertParams(Object builder)throws Exception{
        for(Field f:builder.getClass().getDeclaredFields())if(f.getType().getName().endsWith("$AlertParams")){
            f.setAccessible(true);return f.get(builder);
        }
        throw new IllegalStateException("MIUIX AlertParams missing");
    }
    static android.app.Dialog showMiuixDialog(Object builder,Object params,CharSequence title,CharSequence message,android.view.View customView,
            CharSequence positiveText,DialogInterface.OnClickListener positiveListener,
            CharSequence negativeText,DialogInterface.OnClickListener negativeListener,
            CharSequence neutralText,DialogInterface.OnClickListener neutralListener)throws Exception{
        if(title!=null)Reflect.field(params,"mTitle",title);
        if(message!=null)Reflect.field(params,"mMessage",message);
        if(customView!=null)Reflect.field(params,"mView",customView);
        if(positiveText!=null){Reflect.field(params,"mPositiveButtonText",positiveText);Reflect.field(params,"mPositiveButtonListener",positiveListener);}
        if(negativeText!=null){Reflect.field(params,"mNegativeButtonText",negativeText);Reflect.field(params,"mNegativeButtonListener",negativeListener);}
        if(neutralText!=null){Reflect.field(params,"mNeutralButtonText",neutralText);Reflect.field(params,"mNeutralButtonListener",neutralListener);}
        Method create=null;
        for(Method m:builder.getClass().getDeclaredMethods())if(m.getParameterCount()==0&&android.app.Dialog.class.isAssignableFrom(m.getReturnType())){create=m;break;}
        if(create==null)throw new IllegalStateException("MIUIX Dialog create method missing");
        create.setAccessible(true);
        android.app.Dialog dialog=(android.app.Dialog)create.invoke(builder);
        dialog.show();
        return dialog;
    }
    static void confirmDialog(Activity activity,CharSequence title,CharSequence message,CharSequence confirmText,Runnable onConfirm){
        try{
            Class<?> builderCls=JavaBindings.method("dialog.title").getDeclaringClass();
            Object builder=builderCls.getConstructor(Context.class).newInstance(activity);
            showMiuixDialog(builder,miuixAlertParams(builder),title,message,null,confirmText,(d,w)->onConfirm.run(),"取消",null,null,null);
        }catch(Exception e){
            SecurityUi.message(activity,e);
        }
    }
    static android.widget.EditText miuixEditText(Context context)throws Exception{
        Class<?> cls=HookReflect.findClass("miuix.androidbasewidget.widget.EditText",context.getClassLoader());
        return (android.widget.EditText)cls.getConstructor(Context.class,android.util.AttributeSet.class).newInstance(context,null);
    }
    static void confirmRestartLauncher(Activity activity){
        if(!SecurityUi.valid(activity))return;
        try{
            Class<?> builderCls=JavaBindings.method("dialog.title").getDeclaringClass();
            Object builder=builderCls.getConstructor(Context.class).newInstance(activity);
            showMiuixDialog(builder,miuixAlertParams(builder),"重启桌面生效","名称已保存，是否立即重启桌面使桌面图标文字生效？",null,
                "好的",(d,w)->SecurityUi.async(activity,"正在重启桌面…",()->ProfileRpc.call("restart-launcher",null,-1),()->{}),
                "再等等",null,null,null);
        }catch(Exception e){
            SecurityUi.message(activity,e);
        }
    }
    static void renameDialog(Object fragment,Activity activity,String pkg,int user,CharSequence baseLabel,String currentCustom){
        String defaultLabel=CloneSlots.label(baseLabel,user);
        try{
            Class<?> builderCls=JavaBindings.method("dialog.title").getDeclaringClass();
            Object builder=builderCls.getConstructor(Context.class).newInstance(activity);
            Object params=miuixAlertParams(builder);
            Field ctxField=params.getClass().getDeclaredField("mContext");ctxField.setAccessible(true);
            Object ctx=ctxField.get(params);
            Context dc=ctx instanceof Context?(Context)ctx:activity;
            android.widget.EditText input=miuixEditText(dc);
            input.setSingleLine(true);input.setHint(defaultLabel);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(CloneSlots.MAX_LABEL_CHARS)});
            if(currentCustom!=null){input.setText(currentCustom);input.setSelection(input.getText().length());}
            android.widget.FrameLayout container=new android.widget.FrameLayout(dc);
            int hRes=dc.getResources().getIdentifier("miuix_appcompat_dialog_button_panel_horizontal_margin","dimen",dc.getPackageName());
            int bRes=dc.getResources().getIdentifier("miuix_appcompat_dialog_content_margin_bottom","dimen",dc.getPackageName());
            int hPad=hRes!=0?dc.getResources().getDimensionPixelSize(hRes):SecurityUi.dp(dc,24);
            int bPad=bRes!=0?dc.getResources().getDimensionPixelSize(bRes):SecurityUi.dp(dc,16);
            container.setPadding(hPad,SecurityUi.dp(dc,8),hPad,bPad);
            container.addView(input,new android.widget.FrameLayout.LayoutParams(-1,-2));
            Runnable saveDefault=()->SecurityUi.async(activity,"正在恢复默认名称…",()->rename(pkg,user,""),()->{
                try{refresh(fragment);confirmRestartLauncher(activity);}catch(Exception e){SecurityUi.message(activity,e);}
            });
            showMiuixDialog(builder,params,"修改名称",null,container,
                "确定",(d,w)->{
                    String raw=input.getText()==null?"":input.getText().toString();
                    String clean=CloneSlots.sanitizeLabel(raw);
                    if(clean.equals(currentCustom==null?"":currentCustom))return;
                    String tip=clean.isEmpty()?"正在恢复默认名称…":"正在保存名称…";
                    SecurityUi.async(activity,tip,()->rename(pkg,user,clean),()->{
                        try{refresh(fragment);confirmRestartLauncher(activity);}catch(Exception e){SecurityUi.message(activity,e);}
                    });
                },
                "取消",null,
                currentCustom!=null?"恢复默认":null,currentCustom!=null?(d,w)->saveDefault.run():null);
        }catch(Exception e){
            SecurityUi.message(activity,e);
        }
    }
    static void refresh(Object fragment)throws Exception{
        Context c=(Context)Reflect.call(fragment,"getContext");Activity activity=(Activity)Reflect.call(fragment,"getActivity");
        if(activity==null||!SecurityUi.valid(c))return;
        String pkg=activity.getIntent().getStringExtra("package_name");int selected=activity.getIntent().getIntExtra(USER,-1);
        boolean stockInstalled=ProfileRpc.call("stock-instance",pkg,-1).getBoolean("installed");
        int[] moduleIds=ProfileRpc.call("module-instances",pkg,-1).getIntArray("ids");
        if(moduleIds==null)moduleIds=new int[0];
        int[] ids=new int[1+(stockInstalled?1:0)+moduleIds.length];
        int cursor=0;ids[cursor++]=0;
        if(stockInstalled)ids[cursor++]=CloneSlots.STOCK;
        System.arraycopy(moduleIds,0,ids,cursor,moduleIds.length);
        CharSequence label=c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg,0));
        Map<Integer,String> customLabels=labels(pkg);
        Object category=HookReflect.getAdditionalInstanceField(fragment,"miapp.page");JavaBindings.call("pref.clear",category);
        if(selected>=0){
            boolean exists=selected==CloneSlots.STOCK?stockInstalled:CloneSlots.contains(moduleIds,selected);
            if(!exists){activity.finish();return;}
            String currentCustom=customLabels.get(selected);
            String currentLabel=CloneSlots.label(label,selected,currentCustom);
            android.widget.TextView header=(android.widget.TextView)activity.findViewById(JavaBindings.resource("id/name"));
            if(header!=null)header.setText(currentLabel);
            Object start=pref(c,"miuix.preference.TextPreference","miapp.start","打开应用");JavaBindings.call("pref.add",category,start);
            listener(start,"setOnPreferenceClickListener",value->{SecurityUi.start(c,pkg,selected);return true;});
            Object customRow=pref(c,"miuix.preference.TextPreference","miapp.rename","修改名称");
            JavaBindings.call("text.value",customRow,currentCustom!=null?currentCustom:"默认");
            JavaBindings.call("pref.add",category,customRow);
            listener(customRow,"setOnPreferenceClickListener",value->{renameDialog(fragment,activity,pkg,selected,label,currentCustom);return true;});
            Object danger=HookReflect.getAdditionalInstanceField(fragment,"miapp.danger");
            if(danger!=null){
                JavaBindings.call("pref.clear",danger);
                Object remove=destructivePref(c,"miapp.remove","删除分身");
                JavaBindings.call("pref.add",danger,remove);
                listener(remove,"setOnPreferenceClickListener",value->{
                    confirmDialog(activity,"删除分身","删除后将清除「"+currentLabel+"」的全部数据，且无法恢复。","删除",()->
                        SecurityUi.async(c,"正在删除分身…",()->{
                            Bundle result=ProfileRpc.call("remove",pkg,selected);if(result.getBoolean("stock"))StockClone.change(c,pkg,false);
                        },activity::finish));
                    return true;
                });
            }
            return;
        }
        android.graphics.Bitmap iconBitmap=appIconBitmap(c,pkg);
        for(int id:CloneSlots.USERS){
            boolean exists=CloneSlots.contains(moduleIds,id);
            String custom=exists?customLabels.get(id):null;
            String defaultLabel=CloneSlots.label(label,id);
            Object row=pref(c,"miuix.preference.TextPreference","miapp.user."+id,CloneSlots.label(label,id,custom));
            Reflect.call(row,"setIcon",new android.graphics.drawable.BitmapDrawable(c.getResources(),iconBitmap));
            if(custom!=null)Reflect.call(row,"setSummary","默认："+defaultLabel);
            JavaBindings.call("text.value",row,exists?"已开启":"未创建");Reflect.call(row,"setEnabled",true);
            JavaBindings.call("pref.add",category,row);
            listener(row,"setOnPreferenceClickListener",value->{
                if(exists)open(c,pkg,id);
                else {
                    String createKey=pkg+":"+id;
                    if(!creating.add(createKey))return true;
                    SecurityUi.async(c,"正在创建 "+defaultLabel+"…",()->{
                        try{
                            Bundle result=ProfileRpc.call("add",pkg,id);
                            int created=result.getInt("user",-1);
                            if(created!=id)throw new IllegalStateException("创建槽位不一致：期望 "+id+"，实际 "+created);
                            SecurityUi.prepareClone(created);
                        }finally{creating.remove(createKey);}
                    },()->{try{refresh(fragment);}catch(Exception e){SecurityUi.message(c,e);}});
                }
                return true;
            });
        }
        // Existing legacy data remains reachable for explicit cleanup, with its real fixed identity.
        for(int id:moduleIds)if(!CloneSlots.allowed(id)){
            Object row=pref(c,"miuix.preference.TextPreference","miapp.legacy."+id,CloneSlots.label(label,id,customLabels));
            Reflect.call(row,"setSummary","旧版分身");JavaBindings.call("pref.add",category,row);listener(row,"setOnPreferenceClickListener",value->{open(c,pkg,id);return true;});
        }
        Object personal=Reflect.call(fragment,"findPreference","xspace_setting");Reflect.call(personal,"setEnabled",ids.length>1);
        Object stockRename=HookReflect.getAdditionalInstanceField(fragment,"miapp.stock.rename");
        if(stockRename!=null){
            Reflect.call(stockRename,"setVisible",stockInstalled);
            if(stockInstalled){
                String stockCustom=customLabels.get(CloneSlots.STOCK);
                JavaBindings.call("text.value",stockRename,stockCustom!=null?stockCustom:"默认");
                listener(stockRename,"setOnPreferenceClickListener",value->{renameDialog(fragment,activity,pkg,CloneSlots.STOCK,label,stockCustom);return true;});
            }
        }
        Object defaults=HookReflect.getAdditionalInstanceField(fragment,"miapp.default");dropdown(fragment,defaults,"*",ids,label,customLabels);
        Class<?> settings=HookReflect.findClass("android.provider.MiuiSettings$XSpace",c.getClassLoader());
        for(String field:new String[]{"d","e","f"}){
            Object row=JavaBindings.get("detail."+field,fragment);String key=(String)Reflect.call(row,"getKey");
            String resolverKey=(String)HookReflect.callStaticMethod(settings,"getSettingAppType",key);
            if(!resolverKey.isEmpty())dropdown(fragment,row,resolverKey,ids,label,customLabels);
        }
        Object checkbox=Reflect.call(fragment,"findPreference","checkbox");Reflect.call(checkbox,"setChecked",stockInstalled);
    }
}
