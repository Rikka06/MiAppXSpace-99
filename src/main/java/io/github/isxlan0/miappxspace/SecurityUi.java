// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
package io.github.isxlan0.miappxspace;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;


/** Extends the ROM's existing SecurityCore screens and MIUI resolver dialog. */
final class SecurityUi {
    static final String SETTING="com.miui.xspace.ui.activity.XSpaceSettingActivity";
    static void install(ClassLoader loader)throws Throwable{
        // The stock service must never adopt an extra CLONE when 999 is absent.
        Hooks.hookMethod(JavaBindings.method("stock.user"),new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                if(m.args.length==1&&m.args[0] instanceof UserManager)m.setResult(Reflect.call(m.args[0],"getUserInfo",999));
            }
        });
        AccountResetUi.install(loader);
        Hooks.hookMethod(JavaBindings.method("ui.bind"),new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.args.length!=2||!(m.args[1] instanceof Integer))return;
                List<?> data=(List<?>)JavaBindings.get("ui.data",m.thisObject);
                int position=(Integer)m.args[1];if(position<0||position>=data.size())return;
                Object item=data.get(position);String pkg=(String)JavaBindings.get("ui.package",item);
                if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())return;
                View row=(View)JavaBindings.get("ui.row",m.args[0]);Context context=row.getContext();
                CharSequence label=(CharSequence)JavaBindings.get("ui.label",item);
                row.setOnClickListener(v->NativePages.open(context,pkg,-1));
                TextView title=(TextView)row.findViewById(JavaBindings.resource("id/title"));
                if(title!=null){title.setText(label);title.setContentDescription(label+"，点击管理分身");}
                View toggle=row.findViewById(JavaBindings.resource("id/sliding_button"));
                if(toggle!=null){toggle.setVisibility(View.GONE);toggle.setEnabled(false);toggle.setClickable(false);}
                TextView summary=(TextView)row.findViewById(JavaBindings.resource("id/enable"));
                if(summary!=null){summary.setText("管理分身");summary.setVisibility(View.VISIBLE);}
            }
        });
        NativePages.install(loader);
        Hooks.hookMethod(JavaBindings.method("ui.resolve"),new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                Intent outer=(Intent)JavaBindings.get("resolver.outer",m.thisObject);
                String pkg=outer.getStringExtra("android.intent.extra.xspace_resolver_activity_aim_package");
                if(pkg==null)return;
                int[] ids=ProfileRpc.call("instances",pkg,-1).getIntArray("ids");
                if(ids==null||ids.length<2)return;
                chooser(m.thisObject,outer,pkg,ids);m.setResult(null);
            }
        });
    }
    static int dp(Context c,int n){return (int)(n*c.getResources().getDisplayMetrics().density+.5f);}
    static String name(int id){return CloneSlots.description(id);}
    static void message(Context c,Throwable e){Toast.makeText(c,e.getMessage(),Toast.LENGTH_LONG).show();}
    interface Work{void run()throws Exception;}
    static boolean valid(Context c){
        Context current=c;for(int i=0;i<8;i++){
            if(current instanceof Activity)return !((Activity)current).isFinishing()&&!((Activity)current).isDestroyed();
            if(!(current instanceof ContextWrapper))break;current=((ContextWrapper)current).getBaseContext();
        }
        return true;
    }
    static void async(Context c,String text,Work work,Runnable after){
        Toast.makeText(c,text,Toast.LENGTH_SHORT).show();
        new Thread(()->{
            Throwable error=null;try{work.run();}catch(Throwable e){error=e;}
            Throwable failure=error;new Handler(Looper.getMainLooper()).post(()->{
                if(!valid(c))return;
                if(failure!=null)message(c,failure);else after.run();
            });
        },"XSpace-management").start();
    }
    static void start(Context c,String pkg,int id){
        async(c,"正在启动分身…",()->{ProfileRpc.call("start",pkg,id);prepareClone(id);},()->{
            try{
                Intent launch=c.getPackageManager().getLaunchIntentForPackage(pkg);
                if(launch==null)throw new IllegalStateException("应用没有启动入口");
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);launch.putExtra("android.intent.extra.xspace_userid_selected",true);
                launch.putExtra("android.intent.extra.picked_user_id",id);
                Reflect.call(c,"startActivityAsUser",launch,HookReflect.newInstance(UserHandle.class,id));
            }catch(Exception e){message(c,e);}
        });
    }
    static void prepareClone(int id)throws Exception{
        // Also repairs visibility when the currently loaded system Hook predates this fix.
        ProfileStartup.boot(ProfileBackend.service("activity","android.app.IActivityManager"),
                            ProfileBackend.service("user","android.os.IUserManager"),id);
    }
    static int defaultChooserMaxHeight(int screenHeightPx,float density){
        int maxPx=(int)(420*density+.5f),minPx=(int)(220*density+.5f);
        return Math.min(maxPx,Math.max(minPx,(int)(screenHeightPx*.55f)));
    }
    static int chooserListMaxHeight(int containerHeightMode,int containerHeightSize,int verticalPadding,int footerHeight,int defaultMaxHeight){
        int cap=Math.max(0,defaultMaxHeight);
        if(containerHeightMode==View.MeasureSpec.UNSPECIFIED)return cap;
        int available=Math.max(0,containerHeightSize-verticalPadding-footerHeight);
        return Math.min(cap,available);
    }
    static int clampChooserListHeight(int heightMode,int heightSize,int maxHeight){
        int cap=Math.max(0,maxHeight);
        return heightMode==View.MeasureSpec.UNSPECIFIED?cap:Math.min(Math.max(0,heightSize),cap);
    }
    private static final class ChooserListView extends ListView {
        int maxHeight;
        ChooserListView(Context context,int maxHeight){super(context);this.maxHeight=maxHeight;}
        @Override protected void onMeasure(int widthMeasureSpec,int heightMeasureSpec){
            int limit=clampChooserListHeight(MeasureSpec.getMode(heightMeasureSpec),MeasureSpec.getSize(heightMeasureSpec),maxHeight);
            super.onMeasure(widthMeasureSpec,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST));
        }
        @Override public boolean dispatchTouchEvent(MotionEvent ev){
            // MIUIX AlertDialog wraps @android:id/custom in NestedScrollViewExpandContainer,
            // which intercepts vertical drags unless the scrollable child disallows it.
            ViewParent parent=getParent();
            if(parent!=null){
                int action=ev.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
                    if(canScrollVertically(1)||canScrollVertically(-1))parent.requestDisallowInterceptTouchEvent(true);
                }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    parent.requestDisallowInterceptTouchEvent(false);
                }
            }
            return super.dispatchTouchEvent(ev);
        }
    }
    static void chooser(Object runner,Intent outer,String pkg,int[] ids)throws Exception{
        Activity activity=(Activity)JavaBindings.get("resolver.activity",runner);Context context=activity;
        Intent original=outer.getParcelableExtra("android.intent.extra.xspace_resolver_activity_original_intent");
        if(original==null)throw new IllegalArgumentException("Missing original Intent");
        JavaBindings.set("resolver.original",runner,original);JavaBindings.set("resolver.package",runner,pkg);
        String key=original.getComponent()==null?pkg:original.getComponent().getClassName();
        String calling=original.getStringExtra("miui.intent.extra.xspace_resolver_activity_calling_package");
        if("com.miui.voiceassist".equals(calling)||"com.google.android.googlequicksearchbox".equals(calling))key=calling+"-"+pkg;
        final String savedKey=pkg+"|"+key;
        SharedPreferences prefs=context.getSharedPreferences("miapp_xspace_defaults",0);
        Class<?> settings=HookReflect.findClass("android.provider.MiuiSettings$XSpace",context.getClassLoader());
        int ask=(Integer)HookReflect.callStaticMethod(settings,"getAskType",context,key);
        int saved=outer.getBooleanExtra(ProfileRouting.FORCE_ASK,false)?ResolverDefaults.ASK:
            ResolverDefaults.selected(prefs.getAll(),pkg,key,ask,ids);
        for(int id:ids)if(id==saved){launch(runner,original,outer,id);return;}
        Object builder=JavaBindings.get("resolver.builder",runner);
        JavaBindings.call("dialog.cancelable",builder,false);JavaBindings.call("dialog.icon",builder);JavaBindings.call("dialog.title",builder,"选择要使用的应用");
        android.util.DisplayMetrics dm=context.getResources().getDisplayMetrics();
        int defaultMaxHeight=defaultChooserMaxHeight(dm.heightPixels,dm.density);
        CheckBox remember=new CheckBox(context);remember.setText("下次默认选择此项，不再提示");
        android.content.pm.PackageManager pm=context.getPackageManager();
        CharSequence label=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0));
        Map<Integer,String> customLabels=NativePages.labels(pkg);
        android.graphics.drawable.Drawable baseIcon=pm.getApplicationIcon(pkg);
        android.util.SparseArray<android.graphics.drawable.Drawable> iconCache=new android.util.SparseArray<>();
        ChooserListView listView=new ChooserListView(context,defaultMaxHeight);
        listView.setDivider(null);listView.setDividerHeight(0);
        listView.setVerticalScrollBarEnabled(true);listView.setScrollbarFadingEnabled(false);
        listView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        listView.setNestedScrollingEnabled(true);
        listView.setAdapter(new BaseAdapter(){
            @Override public int getCount(){return ids.length;}
            @Override public Object getItem(int position){return ids[position];}
            @Override public long getItemId(int position){return ids[position];}
            @Override public View getView(int position,View convertView,ViewGroup parent){
                LinearLayout row;ImageView image;TextView text;
                if(convertView instanceof LinearLayout&&((LinearLayout)convertView).getChildCount()==2){
                    row=(LinearLayout)convertView;image=(ImageView)row.getChildAt(0);text=(TextView)row.getChildAt(1);
                }else{
                    row=new LinearLayout(context);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(context,8),dp(context,12),dp(context,8),dp(context,12));
                    row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
                    image=new ImageView(context);row.addView(image,new LinearLayout.LayoutParams(dp(context,48),dp(context,48)));
                    text=new TextView(context);text.setTextSize(17);text.setPadding(dp(context,16),0,0,0);
                    text.setMaxLines(2);text.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.addView(text,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
                }
                int id=ids[position];
                android.graphics.drawable.Drawable icon=iconCache.get(id);
                if(icon==null){
                    android.graphics.drawable.Drawable.ConstantState state=baseIcon.getConstantState();
                    android.graphics.drawable.Drawable fresh=state!=null?state.newDrawable(context.getResources()).mutate():baseIcon;
                    icon=id==0?fresh:pm.getUserBadgedIcon(fresh,UserHandle.getUserHandleForUid(id*100000));
                    iconCache.put(id,icon);
                }
                image.setImageDrawable(icon);
                text.setText(CloneSlots.pickerLabel(label,id,customLabels));
                row.setContentDescription(label+"，"+name(id));
                return row;
            }
        });
        listView.setOnItemClickListener((parent,view,position,rowId)->{
            if(!valid(context))return;
            int id=ids[position];
            try{
                if(remember.isChecked())prefs.edit().putInt(savedKey,id).apply();
                launch(runner,original,outer,id);
            }catch(Exception e){message(context,e);}
        });
        LinearLayout content=new LinearLayout(context){
            @Override protected void onMeasure(int widthMeasureSpec,int heightMeasureSpec){
                int mode=MeasureSpec.getMode(heightMeasureSpec),size=MeasureSpec.getSize(heightMeasureSpec);
                int pad=getPaddingTop()+getPaddingBottom(),footer=0;
                if(mode!=MeasureSpec.UNSPECIFIED){
                    measureChildWithMargins(remember,widthMeasureSpec,0,MeasureSpec.makeMeasureSpec(Math.max(0,size),MeasureSpec.AT_MOST),0);
                    MarginLayoutParams lp=(MarginLayoutParams)remember.getLayoutParams();
                    footer=remember.getMeasuredHeight()+lp.topMargin+lp.bottomMargin;
                }
                listView.maxHeight=chooserListMaxHeight(mode,size,pad,footer,defaultMaxHeight);
                super.onMeasure(widthMeasureSpec,heightMeasureSpec);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(context,20),dp(context,6),dp(context,20),dp(context,8));
        content.addView(listView,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams rememberLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        rememberLp.topMargin=dp(context,6);
        content.addView(remember,rememberLp);
        JavaBindings.call("dialog.view",builder,content);
        JavaBindings.call("dialog.cancel",builder,android.R.string.cancel,(DialogInterface.OnClickListener)(d,n)->activity.finish());
    }
    static void launch(Object runner,Intent original,Intent outer,int id)throws Exception{
        Class<?> compat=HookReflect.findClass("miui.securityspace.XSpaceIntentCompat",runner.getClass().getClassLoader());
        HookReflect.callStaticMethod(compat,"prepareToLeaveUser",original,outer.getIntExtra("io.github.isxlan0.miappxspace.source_user",0));
        original.putExtra("android.intent.extra.xspace_userid_selected",true);
        original.putExtra("android.intent.extra.picked_user_id",id);
        android.util.Log.i(ProfileHook.TAG,"Selected package="+original.getComponent()+" actualUser="+id+" displayNumber="+(id==0?1:1001-id));
        JavaBindings.call("ui.launch",runner,id);
    }
}
