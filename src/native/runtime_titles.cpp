// Modifications Copyright (c) 2026 RikkaX | https://github.com/Rikka06/MiAppXSpace-99
// PolyForm Noncommercial License 1.0.0 (noncommercial only; upstream isxlan0/MiAppRepeatedlyPass is MIT)
#include <android/log.h>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <cstdlib>
#include <cstdio>
#include <mutex>
#include <string>
#include <unordered_map>
#include <sys/stat.h>
#include <sys/mman.h>
#include <unistd.h>
#include "native_layout.h"

extern "C" bool Security_is_xspace_user_id(int32_t);
using GetText=void(*)(uint64_t*,const char*,size_t,int32_t);
using GetUser=void*(*)(void*);
using GetId=int32_t(*)(void*);
static GetText getText=nullptr;
static GetUser getUser=nullptr;
static GetId getId=nullptr;
using Encode=void(*)(void*,void*);
static Encode encode=nullptr;
struct LabelTable {
    std::unordered_map<std::string,std::string> map;
    ino_t inode=0;
    time_t mtimeSec=0;
    long mtimeNsec=0;
    off_t size=-1;
    bool present=false;
};
static std::mutex labelsMutex;
static LabelTable ownerLabels;
static LabelTable customLabels;
#ifndef MIAPP_OWNER_LABELS_PATH
#define MIAPP_OWNER_LABELS_PATH "/data/user_de/0/com.miui.home/files/miapp-owner-labels.tsv"
#endif
#ifndef MIAPP_CUSTOM_LABELS_PATH
#define MIAPP_CUSTOM_LABELS_PATH "/data/user_de/0/com.miui.home/files/miapp-custom-labels.tsv"
#endif
static void reload_table_locked(LabelTable& table,const char* path){
    struct stat state{};
    if(stat(path,&state)){
        if(errno==ENOENT){
            table.map.clear();table.inode=0;table.mtimeSec=0;table.mtimeNsec=0;table.size=-1;table.present=false;
        }
        return;
    }
    if(table.present&&state.st_ino==table.inode&&state.st_mtim.tv_sec==table.mtimeSec&&
       state.st_mtim.tv_nsec==table.mtimeNsec&&state.st_size==table.size)return;
    FILE* file=std::fopen(path,"r");
    if(!file)return;
    std::unordered_map<std::string,std::string> next;char line[8192];
    while(std::fgets(line,sizeof(line),file)){
        size_t len=std::strlen(line);
        if(len==sizeof(line)-1&&line[len-1]!='\n'){
            int ch;while((ch=std::fgetc(file))!=EOF&&ch!='\n'){}
            continue;
        }
        char* tab=std::strchr(line,'\t');if(!tab||tab==line)continue;*tab++=0;
        size_t n=std::strlen(tab);while(n&&(tab[n-1]=='\n'||tab[n-1]=='\r'))tab[--n]=0;
        bool hasText=false;
        for(size_t i=0;i<n;i++){
            unsigned char c=static_cast<unsigned char>(tab[i]);
            if(c<0x20||c==0x7f)tab[i]=' ';
            else if(c!=' ')hasText=true;
        }
        if(hasText&&n<4096)next[std::string(line)]=std::string(tab,n);
    }
    std::fclose(file);table.map.swap(next);
    table.inode=state.st_ino;table.mtimeSec=state.st_mtim.tv_sec;
    table.mtimeNsec=state.st_mtim.tv_nsec;table.size=state.st_size;table.present=true;
}
static std::string lookup_custom_locked(int32_t user,const std::string& package){
    // When miapp-custom-labels.tsv exists (even 0 bytes), it is authoritative so clearing
    // a custom label immediately reverts instead of falling back to stale owner-TSV entries.
    const auto& source=customLabels.present?customLabels.map:ownerLabels.map;
    auto found=source.find(std::to_string(user)+":"+package);
    return (found==source.end()||found->second.empty()||found->second.size()>=4096)?std::string():found->second;
}
static std::string custom_label(int32_t user,const std::string& package){
    std::lock_guard<std::mutex> guard(labelsMutex);
    reload_table_locked(customLabels,MIAPP_CUSTOM_LABELS_PATH);
    if(!customLabels.present)reload_table_locked(ownerLabels,MIAPP_OWNER_LABELS_PATH);
    return lookup_custom_locked(user,package);
}
static std::string resolve_item_title(int32_t user,const std::string& package){
    std::lock_guard<std::mutex> guard(labelsMutex);
    reload_table_locked(customLabels,MIAPP_CUSTOM_LABELS_PATH);
    reload_table_locked(ownerLabels,MIAPP_OWNER_LABELS_PATH);
    std::string custom=lookup_custom_locked(user,package);
    if(!custom.empty())return custom;
    auto owner=ownerLabels.map.find(package);
    if(owner!=ownerLabels.map.end()&&!owner->second.empty()&&owner->second.size()<4096)return user==999?owner->second:owner->second+std::to_string(1001-user);
    return std::string();
}

static bool valid_string(const uint64_t* s,size_t bound){
    return s[0]!=UINT64_MAX&&s[0]<=bound&&s[2]&&s[2]<=s[0]&&s[1]>=4096;
}
static void replace_owned(uint8_t* slot,const std::string& text){
    if(text.empty()||text.size()>4128)return;
    uint64_t old[3];std::memcpy(old,slot,24);
    if(old[0]!=UINT64_MAX&&(old[0]>65536||old[2]>old[0]||(old[0]&&old[1]<4096)))return;
    size_t n=text.size();auto data=static_cast<char*>(std::malloc(n));if(!data)return;
    std::memcpy(data,text.data(),n);
    if(old[0]!=UINT64_MAX&&old[0])std::free(reinterpret_cast<void*>(old[1]));
    const uint64_t out[]={n,reinterpret_cast<uint64_t>(data),n};std::memcpy(slot,out,24);
}
static void numbered_item(void* item,void* serializer){
    auto bytes=static_cast<uint8_t*>(item);uint32_t tag;int32_t user;
    std::memcpy(&tag,bytes+0x200,4);std::memcpy(&user,bytes+0x204,4);
    if(tag==1&&user>=900&&user<=999&&Security_is_xspace_user_id(user)){
        uint64_t pkg[3];std::memcpy(pkg,bytes+0x60,24);
        if(valid_string(pkg,4096)){
            auto title=resolve_item_title(user,std::string(reinterpret_cast<const char*>(pkg[1]),pkg[2]));
            if(!title.empty()){
                replace_owned(bytes+0x30,title);replace_owned(bytes+0x48,title);
            }
        }
    }
    // SseEncode consumes all owned strings. Each replacement has its own native
    // allocation; package, intent, real user ID, and every other field are intact.
    encode(item,serializer);
}

static void numbered_activity(uint64_t* out,const char* package,size_t length,int32_t resource,void* info){
    getText(out,package,length,resource);
    if(!info)return;
    void* handle=getUser(info);if(!handle)return;
    int32_t user=getId(handle);
    if(user<900||user>999||!Security_is_xspace_user_id(user))return;
    // Original get_text returns an owned Option<String> [capacity,pointer,length].
    // DisplayHooks zeroes labelRes when overriding labels, causing get_text to return
    // Option::None (out[0]==UINT64_MAX), so resolve custom/owner labels before checking out.
    if(out[0]!=UINT64_MAX&&(out[0]>65536||out[2]>out[0]||(out[0]&&out[1]<4096)))return;
    std::string pkg=(package&&length>0&&length<4096)?std::string(package,length):std::string();
    std::string replacement=pkg.empty()?std::string():custom_label(user,pkg);
    if(replacement.empty()){
        if(out[0]==UINT64_MAX){
            if(!pkg.empty())replacement=resolve_item_title(user,pkg);
            if(replacement.empty())return;
        }else if(user==999){
            return;
        }else{
            if(!out[2]||out[1]<4096)return;
            std::string suffix=std::to_string(1001-user);
            if(out[2]>65536-suffix.size())return;
            replacement.reserve(out[2]+suffix.size());
            replacement.append(reinterpret_cast<const char*>(out[1]),out[2]);
            replacement.append(suffix);
        }
    }
    size_t size=replacement.size();auto title=static_cast<char*>(std::malloc(size));if(!title)return;
    std::memcpy(title,replacement.data(),size);
    if(out[0]!=UINT64_MAX&&out[0]!=0&&out[0]<=65536&&out[2]<=out[0]&&out[1]>=4096)
        std::free(reinterpret_cast<void*>(out[1]));
    out[0]=size;out[1]=reinterpret_cast<uint64_t>(title);out[2]=size;
    static unsigned logs=0;
    if(__atomic_fetch_add(&logs,1,__ATOMIC_RELAXED)<24)
        __android_log_print(ANDROID_LOG_INFO,"MiAppRuntimeTitles","Activity label user=%d package=%.*s title=%.*s",user,
                            (package&&length<4096)?static_cast<int>(length):0,package?package:"",static_cast<int>(size),title);
}

static bool branch(uintptr_t from,uintptr_t to,uint32_t* out){
    int64_t delta=static_cast<int64_t>(to)-static_cast<int64_t>(from);
    if((delta&3)||delta<-(1LL<<27)||delta>=(1LL<<27))return false;
    *out=0x14000000|(static_cast<uint32_t>(delta/4)&0x03ffffff);return true;
}

bool miapp_install_runtime_titles(uintptr_t base){
    uintptr_t call=base+miapp_layout.titleCall;
    // Validate the exact get_text BL and the following load of Option<String>.
    const auto& pinned=miapp_layout.titleExpected;
    if(std::memcmp(reinterpret_cast<void*>(call),pinned,sizeof(pinned))){
        __android_log_print(ANDROID_LOG_ERROR,"MiAppRuntimeTitles","Activity label bridge mismatch");return false;
    }
    uintptr_t entry=base+miapp_layout.encode;
    const auto& entryPinned=miapp_layout.encodeExpected;
    if(std::memcmp(reinterpret_cast<void*>(entry),entryPinned,sizeof(entryPinned)))return false;
    size_t size=sysconf(_SC_PAGESIZE);uintptr_t page=call&~(size-1);uint32_t* thunk=nullptr;
    for(uintptr_t distance=size;distance<0x07000000&&!thunk;distance+=size){
        const int signs[]={1,-1};
        for(int sign:signs){
            uintptr_t at=page+sign*distance;
            void* p=mmap(reinterpret_cast<void*>(at),size,PROT_READ|PROT_WRITE,
                         MAP_PRIVATE|MAP_ANONYMOUS|MAP_FIXED_NOREPLACE,-1,0);
            if(p==MAP_FAILED)continue;
            if(reinterpret_cast<uintptr_t>(p)==at){thunk=static_cast<uint32_t*>(p);break;}
            munmap(p,size);
        }
    }
    if(!thunk)return false;
    // BL preserves the caller's return address. Capture internal info from x23
    // as the fifth C argument, then tail-call the wrapper through x16.
    const uint32_t ops[]={0xf94002e4,0x58000070,0xd61f0200,0xd503201f};
    std::memcpy(thunk,ops,sizeof(ops));auto hook=numbered_activity;std::memcpy(thunk+4,&hook,8);
    thunk[8]=0x58000050;thunk[9]=0xd61f0200;auto itemHook=numbered_item;std::memcpy(thunk+10,&itemHook,8);
    thunk[16]=entryPinned[0];uint32_t redirect=0,itemRedirect=0;
    if(!branch(call,reinterpret_cast<uintptr_t>(thunk),&redirect)||
       !branch(entry,reinterpret_cast<uintptr_t>(thunk+8),&itemRedirect)||
       !branch(reinterpret_cast<uintptr_t>(thunk+17),entry+4,thunk+17)){munmap(thunk,size);return false;}
    redirect|=0x80000000;
    __builtin___clear_cache(reinterpret_cast<char*>(thunk),reinterpret_cast<char*>(thunk)+72);
    if(mprotect(thunk,size,PROT_READ|PROT_EXEC)||mprotect(reinterpret_cast<void*>(page),size,PROT_READ|PROT_WRITE|PROT_EXEC)){
        munmap(thunk,size);return false;
    }
    getText=reinterpret_cast<GetText>(base+miapp_layout.getText);
    getUser=reinterpret_cast<GetUser>(base+miapp_layout.getUser);
    getId=reinterpret_cast<GetId>(base+miapp_layout.getId);
    encode=reinterpret_cast<Encode>(thunk+16);
    uintptr_t itemPage=entry&~(size-1);
    if(mprotect(reinterpret_cast<void*>(itemPage),size,PROT_READ|PROT_WRITE|PROT_EXEC)){
        mprotect(reinterpret_cast<void*>(page),size,PROT_READ|PROT_EXEC);munmap(thunk,size);return false;
    }
    __atomic_store_n(reinterpret_cast<uint32_t*>(entry),itemRedirect,__ATOMIC_RELEASE);
    __builtin___clear_cache(reinterpret_cast<char*>(entry),reinterpret_cast<char*>(entry)+4);
    __atomic_store_n(reinterpret_cast<uint32_t*>(call),redirect,__ATOMIC_RELEASE);
    __builtin___clear_cache(reinterpret_cast<char*>(call),reinterpret_cast<char*>(call)+4);
    mprotect(reinterpret_cast<void*>(page),size,PROT_READ|PROT_EXEC);
    mprotect(reinterpret_cast<void*>(itemPage),size,PROT_READ|PROT_EXEC);
    __android_log_print(ANDROID_LOG_INFO,"MiAppRuntimeTitles","Native activity labels active: 999=base, 998=3..900=101");return true;
}
