// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
#include <cassert>
#include <string>
static std::string labelPath;
static std::string customPath;
#define MIAPP_OWNER_LABELS_PATH labelPath.c_str()
#define MIAPP_CUSTOM_LABELS_PATH customPath.c_str()
#include "../src/native/runtime_titles.cpp"
MiappLayout miapp_layout{};
extern "C" bool Security_is_xspace_user_id(int32_t id){return id>=900&&id<=999;}

static void owned(uint64_t* out,const std::string& text){
    void* data=std::malloc(text.size());assert(data);std::memcpy(data,text.data(),text.size());
    out[0]=text.size();out[1]=reinterpret_cast<uint64_t>(data);out[2]=text.size();
}
static std::string text(const uint64_t* slot){return {reinterpret_cast<const char*>(slot[1]),static_cast<size_t>(slot[2])};}
static int expectedUser;
static std::string expectedLabel;
static uint64_t packagePointer;
static bool consumed;
static void consume(void* item,void*){
    auto bytes=static_cast<uint8_t*>(item);
    assert(*reinterpret_cast<int32_t*>(bytes+0x204)==expectedUser);
    for(auto at:{0x30,0x48}){
        auto slot=reinterpret_cast<uint64_t*>(bytes+at);
        assert(text(slot)==expectedLabel);std::free(reinterpret_cast<void*>(slot[1]));
    }
    auto package=reinterpret_cast<uint64_t*>(bytes+0x60);
    assert(package[1]==packagePointer&&text(package)=="com.test.app");
    std::free(reinterpret_cast<void*>(package[1]));consumed=true;
}
static void write_tsv(const std::string& path,const std::string& content){
    std::string temp=path+".tmp";
    FILE* file=std::fopen(temp.c_str(),"w");assert(file);
    assert(std::fwrite(content.data(),1,content.size(),file)==content.size());
    assert(std::fclose(file)==0);
    assert(std::rename(temp.c_str(),path.c_str())==0);
}
static void run_item(int user,const std::string& expect,bool noneSlots=false){
    alignas(8) uint8_t item[0x208]={};
    *reinterpret_cast<uint32_t*>(item+0x200)=1;
    *reinterpret_cast<int32_t*>(item+0x204)=user;
    if(noneSlots){
        for(auto at:{0x30,0x48}){
            auto slot=reinterpret_cast<uint64_t*>(item+at);
            slot[0]=UINT64_MAX;slot[1]=0;slot[2]=0;
        }
    }else{
        // Pre-numbered values must be rebuilt from owner/custom labels, not doubled.
        owned(reinterpret_cast<uint64_t*>(item+0x30),"旧名称3");
        owned(reinterpret_cast<uint64_t*>(item+0x48),"旧名称3");
    }
    auto package=reinterpret_cast<uint64_t*>(item+0x60);owned(package,"com.test.app");packagePointer=package[1];
    expectedUser=user;expectedLabel=expect;
    consumed=false;numbered_item(item,nullptr);assert(consumed);
}
int main(int argc,char** argv){
    assert(argc==2);labelPath=argv[1];customPath=labelPath+".custom";
    unlink(customPath.c_str());
    write_tsv(labelPath,"com.test.app\t微信\n");
    encode=consume;
    for(int user:{0,899,900,991,992,997,998,999,1019}){
        run_item(user,user==999?"微信":(user>=900&&user<=998?"微信"+std::to_string(1001-user):"旧名称3"));
    }
    getText=[](uint64_t* out,const char*,size_t,int32_t){owned(out,"微信");};
    getUser=[](void* info)->void*{return info;};getId=[](void* handle){return *static_cast<int32_t*>(handle);};
    for(int user:{0,899,900,991,992,997,998,999,1019}){
        uint64_t out[3]={};numbered_activity(out,"com.test.app",12,1,&user);
        assert(text(out)==(user>=900&&user<=998?"微信"+std::to_string(1001-user):"微信"));
        std::free(reinterpret_cast<void*>(out[1]));
    }
    // Custom per-(user,pkg) labels override both numbered_item and numbered_activity;
    // bogus non-clone entries, oversized entries (>=4096), and overlong lines (>8191) are ignored.
    std::string oversized(4096,'A');
    std::string overlong(9000,'B');
    write_tsv(labelPath,
        "com.test.app\t微信\n"
        "999:com.test.app\t主号微信\n"
        "998:com.test.app\t工作\t微信🚀\n"
        "900:com.test.app\t测试账号101\n"
        "997:com.test.app\t"+oversized+"\n"
        "996:com.test.app\t   \t  \n"
        "0:com.test.app\t非法主应用\n"
        "899:com.test.app\t非法槽位\n"
        +overlong+"\tbroken\n"
        "991:com.test.app\t超长行后仍有效\n");
    for(int user:{0,899,900,991,992,996,997,998,999,1019}){
        std::string expect=user==999?"主号微信":user==998?"工作 微信🚀":user==900?"测试账号101":user==991?"超长行后仍有效":
                           (user>=900&&user<=998?"微信"+std::to_string(1001-user):"旧名称3");
        run_item(user,expect);
        uint64_t out[3]={};numbered_activity(out,"com.test.app",12,1,&user);
        std::string actExpect=user==999?"主号微信":user==998?"工作 微信🚀":user==900?"测试账号101":user==991?"超长行后仍有效":
                              (user>=900&&user<=998?"微信"+std::to_string(1001-user):"微信");
        assert(text(out)==actExpect);
        std::free(reinterpret_cast<void*>(out[1]));
    }
    // None (UINT64_MAX) item slots and null/empty activity package remain memory-safe.
    run_item(998,"工作 微信🚀",true);
    {
        int user=998;uint64_t out[3]={};numbered_activity(out,nullptr,0,1,&user);
        assert(text(out)=="微信3");std::free(reinterpret_cast<void*>(out[1]));
    }
    // Removing custom label via atomic TSV update restores default (999=base, 998..900=base+(1001-user)).
    write_tsv(labelPath,"com.test.app\t微信\n");
    run_item(998,"微信3");
    run_item(999,"微信");
    {
        int user=998;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,1,&user);
        assert(text(out)=="微信3");std::free(reinterpret_cast<void*>(out[1]));
        user=999;numbered_activity(out,"com.test.app",12,1,&user);
        assert(text(out)=="微信");std::free(reinterpret_cast<void*>(out[1]));
    }
    // DisplayHooks zeroes labelRes so getText returns Option::None (out[0]==UINT64_MAX, out[1]=0, out[2]=0).
    // Authoritative custom TSV must resolve without freeing out[1], and hot-reload on update/clear while owner TSV stays untouched.
    write_tsv(labelPath,
        "com.test.app\t微信\n"
        "997:com.test.app\t旧缓存\n"
        "999:com.test.app\t旧主号\n");
    write_tsv(customPath,
        "997:com.test.app\tMUSE\n"
        "999:com.test.app\t主号自定义\n");
    getText=[](uint64_t* out,const char*,size_t,int32_t){out[0]=UINT64_MAX;out[1]=0;out[2]=0;};
    {
        int user=997;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,0,&user);
        assert(out[0]!=UINT64_MAX&&text(out)=="MUSE");std::free(reinterpret_cast<void*>(out[1]));
        user=999;numbered_activity(out,"com.test.app",12,0,&user);
        assert(out[0]!=UINT64_MAX&&text(out)=="主号自定义");std::free(reinterpret_cast<void*>(out[1]));
        user=998;numbered_activity(out,"com.test.app",12,0,&user);
        assert(out[0]!=UINT64_MAX&&text(out)=="微信3");std::free(reinterpret_cast<void*>(out[1]));
        user=997;numbered_activity(out,"com.unknown.app",15,0,&user);
        assert(out[0]==UINT64_MAX&&out[1]==0&&out[2]==0);
    }
    // Non-zero uninitialized niche payload under Option::None must never be passed to std::free.
    getText=[](uint64_t* out,const char*,size_t,int32_t){out[0]=UINT64_MAX;out[1]=0x123456;out[2]=99;};
    {
        int user=997;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,0,&user);
        assert(out[0]!=UINT64_MAX&&text(out)=="MUSE");std::free(reinterpret_cast<void*>(out[1]));
    }
    getText=[](uint64_t* out,const char*,size_t,int32_t){out[0]=UINT64_MAX;out[1]=0;out[2]=0;};
    // Hot reload same-size update in custom TSV while owner TSV is untouched.
    write_tsv(customPath,"997:com.test.app\t新名称\n");
    {
        int user=997;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,0,&user);
        assert(text(out)=="新名称");std::free(reinterpret_cast<void*>(out[1]));
        run_item(997,"新名称");
    }
    write_tsv(customPath,"997:com.test.app\t再改名\n");
    {
        int user=997;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,0,&user);
        assert(text(out)=="再改名");std::free(reinterpret_cast<void*>(out[1]));
        run_item(997,"再改名");
    }
    // Empty (0-byte) custom TSV stays authoritative: reverts to owner/default, ignoring stale custom lines in owner TSV.
    write_tsv(customPath,"");
    {
        int user=999;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,0,&user);
        assert(text(out)=="微信");std::free(reinterpret_cast<void*>(out[1]));
        user=997;numbered_activity(out,"com.test.app",12,0,&user);
        assert(text(out)=="微信4");std::free(reinterpret_cast<void*>(out[1]));
        run_item(999,"微信");
        run_item(997,"微信4");
    }
    // Removing custom TSV (ENOENT) falls back to user:pkg entries in owner TSV for backward compatibility.
    assert(!unlink(customPath.c_str()));
    {
        int user=997;uint64_t out[3]={};numbered_activity(out,"com.test.app",12,0,&user);
        assert(text(out)=="旧缓存");std::free(reinterpret_cast<void*>(out[1]));
        run_item(997,"旧缓存");
    }
    assert(!unlink(labelPath.c_str()));
    puts("PASS: item/activity default+custom titles 999=base, 998=3..900=101; Option::None, hot custom TSV reload/clear, fallback, UTF-8, bounds and ownership verified");
}
