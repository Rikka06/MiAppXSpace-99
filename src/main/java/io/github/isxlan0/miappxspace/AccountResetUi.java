// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.util.concurrent.atomic.AtomicBoolean;


/** Keeps the original MIUI confirmation and handles its confirmed whole-account action. */
final class AccountResetUi {
    static final AtomicBoolean running=new AtomicBoolean();
    static void install(ClassLoader loader){
        Hooks.hookMethod(JavaBindings.method("dialog.messageId"),new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                // Resolve the account-delete prompt by its resource identity.
                if(!Integer.valueOf(JavaBindings.resource("string/stop_xspace_alert_content")).equals(m.args[0]))return;
                JavaBindings.call("dialog.message",m.thisObject,"确认后将删除全部应用分身及其数据，且无法恢复。");
                m.setResult(null);
            }
        });
        Hooks.hookMethod(JavaBindings.method("reset.preferences"),new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                Bundle plan;
                try{plan=ProfileRpc.call("reset-plan",null,-1);}
                catch(Throwable e){android.util.Log.e(ProfileHook.TAG,"reset-plan failed",e);return;}
                int[] ids=plan.getIntArray("ids");
                int emptyCount=plan.getInt("emptyCount",0),staleKeys=plan.getInt("staleKeyCount",0);
                Object category=JavaBindings.get("reset.category",m.thisObject),row=JavaBindings.get("reset.row",m.thisObject);
                if((ids!=null&&ids.length>0)||plan.getBoolean("stale")){
                    Reflect.call(row,"setOrder",10);
                    JavaBindings.call("pref.add",category,row);
                    Reflect.call(row,"setVisible",true);Reflect.call(row,"setEnabled",true);
                    Reflect.call(row,"setSummary","删除系统分身及全部新增分身");
                }
                if(emptyCount>0||staleKeys>0){
                    Context c=(Context)Reflect.call(m.thisObject,"getContext");
                    Activity activity=(Activity)Reflect.call(m.thisObject,"getActivity");
                    Object pruneRow=Reflect.call(m.thisObject,"findPreference","miapp.prune.empty");
                    if(pruneRow==null){
                        pruneRow=NativePages.pref(c,"miuix.preference.TextPreference","miapp.prune.empty","清理残留空间");
                        Reflect.call(pruneRow,"setOrder",0);
                        JavaBindings.call("pref.add",category,pruneRow);
                    }
                    Reflect.call(pruneRow,"setVisible",true);Reflect.call(pruneRow,"setEnabled",true);
                    Reflect.call(pruneRow,"setSummary",emptyCount>0?"发现 "+emptyCount+" 个已卸载分身遗留的空空间":"清理已卸载分身遗留的配置记录");
                    Object targetRow=pruneRow;
                    NativePages.listener(pruneRow,"setOnPreferenceClickListener",value->{
                        if(activity==null||!SecurityUi.valid(activity))return false;
                        NativePages.confirmDialog(activity,"清理残留空间","将清除已卸载分身遗留的空空间与配置，不会影响现有分身数据。","清理",()->{
                            Context app=activity.getApplicationContext();
                            if(!running.compareAndSet(false,true)){
                                Toast.makeText(app,"正在清理中，请稍候…",Toast.LENGTH_SHORT).show();
                                return;
                            }
                            Toast.makeText(app,"正在清理残留空间…",Toast.LENGTH_SHORT).show();
                            new Thread(()->{
                                Throwable failure=null;int removedSpaces=0,prunedKeys=0;
                                try{
                                    Bundle res=ProfileRpc.call("prune",null,-1);
                                    removedSpaces=res.getInt("removedSpaces",0);prunedKeys=res.getInt("prunedKeys",0);
                                }catch(Throwable e){failure=e;android.util.Log.e(ProfileHook.TAG,"Prune empty spaces failed",e);}
                                finally{running.set(false);}
                                Throwable error=failure;int rs=removedSpaces,pk=prunedKeys;
                                new Handler(Looper.getMainLooper()).post(()->{
                                    if(error==null){
                                        String done=rs>0&&pk>0?"已清理 "+rs+" 个残留空间与 "+pk+" 条残留配置":rs>0?"已清理 "+rs+" 个残留空间":pk>0?"已清理 "+pk+" 条残留配置":"暂无残留空间需要清理";
                                        Toast.makeText(app,done,Toast.LENGTH_LONG).show();
                                        try{Reflect.call(targetRow,"setVisible",false);}catch(Throwable ignored){}
                                    }else{
                                        String msg=error.getMessage();
                                        Toast.makeText(app,msg!=null&&!msg.isEmpty()?msg:error.toString(),Toast.LENGTH_LONG).show();
                                    }
                                });
                            },"XSpace-prune").start();
                        });
                        return true;
                    });
                }
            }
        });
        Hooks.hookMethod(JavaBindings.method("reset.click"),new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                if(((Integer)JavaBindings.get("reset.kind",m.thisObject))!=0||!Integer.valueOf(-1).equals(m.args[1]))return;
                Activity activity=(Activity)JavaBindings.get("reset.activity",m.thisObject);
                if(!activity.getClass().getName().equals("com.miui.xspace.ui.activity.XSpaceUninstallActivity"))return;
                m.setResult(null);
                ((DialogInterface)m.args[0]).dismiss();
                Context app=activity.getApplicationContext();
                if(!running.compareAndSet(false,true)){
                    Toast.makeText(app,"正在删除全部分身，请稍候…",Toast.LENGTH_SHORT).show();
                    if(SecurityUi.valid(activity))activity.finish();
                    return;
                }
                Toast.makeText(app,"正在删除全部分身及数据…",Toast.LENGTH_SHORT).show();
                new Thread(()->{
                    Throwable failure=null;
                    try{ProfileRpc.call("reset",null,-1);}
                    catch(Throwable e){failure=e;android.util.Log.e(ProfileHook.TAG,"Account reset failed",e);}
                    finally{running.set(false);}
                    Throwable error=failure;
                    new Handler(Looper.getMainLooper()).post(()->{
                        if(error==null){
                            app.getSharedPreferences("miapp_xspace_defaults",0).edit().clear().commit();
                            try{android.provider.Settings.Secure.putInt(app.getContentResolver(),"xSpace_used",0);}
                            catch(Throwable e){android.util.Log.w(ProfileHook.TAG,"Cannot clear xSpace_used",e);}
                            Toast.makeText(app,"已删除全部应用分身，请重启设备",Toast.LENGTH_LONG).show();
                        }else{
                            String msg=error.getMessage();
                            Toast.makeText(app,msg!=null&&!msg.isEmpty()?msg:error.toString(),Toast.LENGTH_LONG).show();
                        }
                        if(SecurityUi.valid(activity))activity.finish();
                    });
                },"XSpace-reset").start();
            }
        });
    }
}
