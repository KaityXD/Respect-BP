#define _GNU_SOURCE
#include <jni.h>
#include <jvmti.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <stdbool.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <dlfcn.h>
#include <pthread.h>
#include <signal.h>
#include <elf.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>

static JavaVM* g_jvm = NULL;
static uintptr_t g_jvm_base = 0;
static uintptr_t g_jvm_end = 0;
static char g_jvm_path[1024] = {0};
static volatile bool g_running = true;
static pthread_t g_watchdog_tid;

// Direct raw Linux x86_64 kernel syscall to bypass any hooked libc exit/abort
static void trigger_kernel_suicide(void) {
#if defined(__x86_64__)
    __asm__ volatile (
        "mov $231, %%rax\n\t" // SYS_exit_group
        "mov $137, %%rdi\n\t" // SIGKILL exit code
        "syscall\n\t"
        :
        :
        : "rax", "rdi"
    );
#elif defined(__aarch64__)
    __asm__ volatile (
        "mov x8, #94\n\t"     // SYS_exit_group on aarch64
        "mov x0, #137\n\t"
        "svc #0\n\t"
        :
        :
        : "x0", "x8"
    );
#endif
    kill(getpid(), SIGKILL);
    *(volatile int*)0 = 0xDEAD;
}

// Scans /proc/self/maps to locate libjvm.so in memory and on disk
static bool locate_hotspot_memory(void) {
    FILE* fp = fopen("/proc/self/maps", "r");
    if (!fp) return false;

    char line[1024];
    uintptr_t min_addr = UINTPTR_MAX;
    uintptr_t max_addr = 0;
    bool found = false;

    while (fgets(line, sizeof(line), fp)) {
        if (strstr(line, "libjvm.so")) {
            uintptr_t start, end;
            char perms[8];
            int offset;
            char path[1024] = {0};

            if (sscanf(line, "%lx-%lx %s %x %*s %*s %1023[^\n]", &start, &end, perms, &offset, path) >= 4) {
                found = true;
                if (start < min_addr) min_addr = start;
                if (end > max_addr) max_addr = end;

                // Anomaly check: .text segment of libjvm.so must NEVER be writable!
                // If perms contains 'w' and 'x', someone called mprotect to install hooks!
                if (strchr(perms, 'w') && strchr(perms, 'x')) {
                    fclose(fp);
                    return false; // Compromised page permissions!
                }

                if (g_jvm_path[0] == '\0' && path[0] != '\0') {
                    snprintf(g_jvm_path, sizeof(g_jvm_path), "%s", path);
                }
            }
        }
    }
    fclose(fp);

    if (found && min_addr < max_addr) {
        g_jvm_base = min_addr;
        g_jvm_end = max_addr;
        return true;
    }
    return false;
}

// Compares in-memory prologue bytes of JVM_DefineClassWithSource against clean on-disk ELF
static bool verify_define_class_prologue(void) {
    void* fn = dlsym(RTLD_DEFAULT, "JVM_DefineClassWithSource");
    if (!fn) {
        fn = dlsym(RTLD_DEFAULT, "JVM_DefineClass");
    }
    if (!fn) return true; // Symbol not directly visible, skip direct prologue

    uint8_t* code = (uint8_t*)fn;

    // Check for obvious trampoline opcodes
    // 0xE9: jmp rel32 (MinHook, Detours)
    // 0xEB: jmp rel8
    // 0xFF 0x25: jmp [rip + offset] (x64 MinHook / Frida)
    // 0x48 0xB8: movabs rax, imm64
    // 0xCC: int3 breakpoint
    if (code[0] == 0xE9 || code[0] == 0xEB || code[0] == 0xCC) {
        return false;
    }
    if (code[0] == 0xFF && code[1] == 0x25) {
        return false;
    }
    if (code[0] == 0x48 && code[1] == 0xB8) {
        return false;
    }

    // Advanced: Disk-to-memory ELF comparison if path is known
    if (g_jvm_path[0] != '\0') {
        int fd = open(g_jvm_path, O_RDONLY);
        if (fd >= 0) {
            struct stat st;
            if (fstat(fd, &st) == 0 && st.st_size > (off_t)sizeof(Elf64_Ehdr)) {
                void* disk_map = mmap(NULL, st.st_size, PROT_READ, MAP_PRIVATE, fd, 0);
                if (disk_map != MAP_FAILED) {
                    Elf64_Ehdr* ehdr = (Elf64_Ehdr*)disk_map;
                    if (memcmp(ehdr->e_ident, ELFMAG, SELFMAG) == 0) {
                        Elf64_Shdr* shdrs = (Elf64_Shdr*)((uintptr_t)disk_map + ehdr->e_shoff);
                        Elf64_Shdr* dynsym_sh = NULL;
                        Elf64_Shdr* dynstr_sh = NULL;

                        for (int i = 0; i < ehdr->e_shnum; i++) {
                            if (shdrs[i].sh_type == SHT_DYNSYM) dynsym_sh = &shdrs[i];
                            else if (shdrs[i].sh_type == SHT_STRTAB && i != ehdr->e_shstrndx) {
                                if (!dynstr_sh) dynstr_sh = &shdrs[i];
                            }
                        }

                        if (dynsym_sh && dynstr_sh) {
                            Elf64_Sym* syms = (Elf64_Sym*)((uintptr_t)disk_map + dynsym_sh->sh_offset);
                            char* strings = (char*)((uintptr_t)disk_map + dynstr_sh->sh_offset);
                            int sym_count = dynsym_sh->sh_size / sizeof(Elf64_Sym);

                            for (int i = 0; i < sym_count; i++) {
                                const char* sname = strings + syms[i].st_name;
                                if (strcmp(sname, "JVM_DefineClassWithSource") == 0 ||
                                    strcmp(sname, "JVM_DefineClass") == 0) {
                                    uintptr_t sym_rva = syms[i].st_value;

                                    // Find PT_LOAD segment matching this symbol
                                    Elf64_Phdr* phdrs = (Elf64_Phdr*)((uintptr_t)disk_map + ehdr->e_phoff);
                                    for (int p = 0; p < ehdr->e_phnum; p++) {
                                        if (phdrs[p].p_type == PT_LOAD &&
                                            sym_rva >= phdrs[p].p_vaddr &&
                                            sym_rva < phdrs[p].p_vaddr + phdrs[p].p_memsz) {
                                            uintptr_t file_offset = phdrs[p].p_offset + (sym_rva - phdrs[p].p_vaddr);
                                            uint8_t* disk_code = (uint8_t*)((uintptr_t)disk_map + file_offset);

                                            // Compare first 12 bytes
                                            if (memcmp(code, disk_code, 12) != 0) {
                                                munmap(disk_map, st.st_size);
                                                close(fd);
                                                return false; // Hooked! Memory does not match disk binary!
                                            }
                                            break;
                                        }
                                    }
                                    break;
                                }
                            }
                        }
                    }
                    munmap(disk_map, st.st_size);
                }
            }
            close(fd);
        }
    }

    return true;
}

// Verifies JVMTI environment vtable integrity
static bool verify_jvmti_vtable(void) {
    if (!g_jvm || g_jvm_base == 0 || g_jvm_end == 0) return true;

    // Guard against calling JVMTI GetEnv from unattached native OS threads
    JNIEnv* test_env = NULL;
    if ((*g_jvm)->GetEnv(g_jvm, (void**)&test_env, JNI_VERSION_21) != JNI_OK || !test_env) {
        return true; // Not an attached Java thread; querying JVMTI would cause HotSpot SEGV
    }

    jvmtiEnv* jvmti = NULL;
    jint res = (*g_jvm)->GetEnv(g_jvm, (void**)&jvmti, JVMTI_VERSION_1_2);
    if (res != JNI_OK || !jvmti) {
        return true; // JVMTI not enabled, good
    }

    void** vtable = *(void***)jvmti;
    if (!vtable) return true;

    // Check critical function pointers in jvmtiInterface_1_
    // They MUST all point within [g_jvm_base, g_jvm_end]!
    for (int i = 0; i < 120; i++) {
        uintptr_t fn = (uintptr_t)vtable[i];
        if (fn != 0) {
            if (fn < g_jvm_base || fn >= g_jvm_end) {
                return false; // Function pointer was hijacked by Frida or external agent!
            }
        }
    }

    return true;
}

// Comprehensive integrity check
static bool perform_full_check(void) {
    if (!locate_hotspot_memory()) {
        return false;
    }
    if (!verify_define_class_prologue()) {
        return false;
    }
    if (!verify_jvmti_vtable()) {
        return false;
    }
    return true;
}

// Background native watchdog thread
static void* watchdog_thread_routine(void* arg) {
    (void)arg;
    struct timespec ts;

    while (g_running) {
        ts.tv_sec = 0;
        ts.tv_nsec = 300000000 + (rand() % 200000000); // 300-500ms
        nanosleep(&ts, NULL);

        // Continuous low-level memory checks that never touch HotSpot internals
        if (!locate_hotspot_memory() || !verify_define_class_prologue()) {
            trigger_kernel_suicide();
        }
    }
    return NULL;
}

// JNI Entrypoint
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    (void)reserved;
    g_jvm = vm;

    if (!perform_full_check()) {
        trigger_kernel_suicide();
        return JNI_ERR;
    }

    // Launch background native watchdog thread
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
    pthread_create(&g_watchdog_tid, &attr, watchdog_thread_routine, NULL);
    pthread_attr_destroy(&attr);

    return JNI_VERSION_21;
}

JNIEXPORT void JNICALL JNI_OnUnload(JavaVM* vm, void* reserved) {
    (void)vm;
    (void)reserved;
    g_running = false;
}

// JNI method: kat.respect.b2.auth.NativeGuard.verifyHotSpotIntegrity()
JNIEXPORT jboolean JNICALL Java_kat_respect_b2_auth_NativeGuard_verifyHotSpotIntegrity(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    return perform_full_check() ? JNI_TRUE : JNI_FALSE;
}
