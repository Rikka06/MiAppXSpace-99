// Standalone Android test for DE status publishing, directory creation, retry and fork isolation.
#include <cassert>
#include <cstdio>
#include <fstream>
#include <string>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

static std::string statusPath;
#define MIAPP_NATIVE_STATUS_PATH statusPath.c_str()
#include "../src/native/dart_badge.cpp"

extern "C" bool Security_is_xspace_user_id(int32_t){return false;}
extern "C" void miapp_dart_x1(){}
extern "C" void miapp_dart_x2(){}
int miapp_scan_runtime(MiappLayout&,uintptr_t&,uintptr_t&){return 0;}
const char* miapp_scan_error(){return "stub";}
bool miapp_validate_runtime(){return false;}
bool miapp_install_runtime_titles(uintptr_t){return false;}

static std::string read_all(const std::string& path){
    std::ifstream in(path);
    assert(bool(in));
    return std::string((std::istreambuf_iterator<char>(in)),std::istreambuf_iterator<char>());
}

int main(int argc,char** argv){
    assert(argc==2);
    std::string base=argv[1];
    pid_t pid=getpid();

    // 1. Auto-create missing leaf directory (e.g. /data/user_de/0/com.miui.home/files).
    std::string leafDir=base+"/files";
    statusPath=leafDir+"/miapp-native.status";
    assert(native_status("ready","ok"));
    std::string text=read_all(statusPath);
    assert(text.find("state=ready\n")!=std::string::npos);
    assert(text.find("detail=ok\n")!=std::string::npos);
    assert(text.find("pid="+std::to_string(pid)+"\n")!=std::string::npos);
    struct stat st{};
    assert(stat((statusPath+"."+std::to_string(pid)+".tmp").c_str(),&st)!=0);

    // 2. Failed terminal status write records pending retry, throttles within 1s, then recovers.
    published_status_pid.store(0,std::memory_order_release);
    statusPath=base+"/missing/deep/miapp-native.status";
    publish_terminal_status(pid,"ready","recovered");
    assert(published_status_pid.load(std::memory_order_acquire)!=pid);

    std::string recoveredPath=leafDir+"/recovered.status";
    statusPath=recoveredPath;
    // Throttled right after failure: should not write yet.
    retry_terminal_status(pid);
    assert(published_status_pid.load(std::memory_order_acquire)!=pid);
    assert(stat(recoveredPath.c_str(),&st)!=0);

    // Advance attempt age past retry interval and verify recovery.
    {
        std::lock_guard<std::mutex> lock(status_mutex);
        last_status_attempt-=MIAPP_STATUS_RETRY_MS+10;
    }
    retry_terminal_status(pid);
    assert(published_status_pid.load(std::memory_order_acquire)==pid);
    text=read_all(recoveredPath);
    assert(text.find("state=ready\n")!=std::string::npos);
    assert(text.find("detail=recovered\n")!=std::string::npos);

    // 3. Forked child does not inherit parent's published_status_pid.
    pid_t child=fork();
    assert(child>=0);
    if(child==0){
        assert(published_status_pid.load(std::memory_order_acquire)!=getpid());
        assert(startup.state(getpid())==MiappInstallState::Pending);
        _exit(0);
    }
    int childStatus=0;
    assert(waitpid(child,&childStatus,0)==child&&WIFEXITED(childStatus)&&WEXITSTATUS(childStatus)==0);

    puts("PASS: native status DE mkdir, retry recovery, throttling and fork isolation");
    return 0;
}
