#include <jni.h>
#include <cerrno>
#include <fcntl.h>
#include <sys/syscall.h>
#include <unistd.h>

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_kkkhs_pocketrun_AtomicSamplePublisher_renameNoReplace(
        JNIEnv* env, jobject, jstring source, jstring target) {
    const char* from = env->GetStringUTFChars(source, nullptr);
    if (from == nullptr) return JNI_FALSE;
    const char* to = env->GetStringUTFChars(target, nullptr);
    if (to == nullptr) {
        env->ReleaseStringUTFChars(source, from);
        return JNI_FALSE;
    }
    constexpr unsigned int noReplace = 1;
    const long result = syscall(__NR_renameat2, AT_FDCWD, from, AT_FDCWD, to, noReplace);
    const int error = errno;
    env->ReleaseStringUTFChars(source, from);
    env->ReleaseStringUTFChars(target, to);
    if (result == 0) return JNI_TRUE;
    if (error == EEXIST) return JNI_FALSE;
    jclass exception = env->FindClass("java/io/IOException");
    if (exception != nullptr) {
        env->ThrowNew(exception, "Atomic no-replace sample publication failed; no replacement fallback was performed.");
    }
    return JNI_FALSE;
}

#ifndef NDEBUG
#include <cstdio>
#include <cstring>
#include <signal.h>

namespace {

void Throw(JNIEnv* env, const char* class_name, const char* message) {
    jclass type = env->FindClass(class_name);
    if (type != nullptr) {
        env->ThrowNew(type, message);
        env->DeleteLocalRef(type);
    }
}

void ThrowIoErrno(JNIEnv* env, const char* operation) {
    const int saved_errno = errno;
    char message[256];
    std::snprintf(message, sizeof(message), "%s: %s", operation, std::strerror(saved_errno));
    Throw(env, "java/io/IOException", message);
}

int MoveAboveStdio(int fd) {
    if (fd < 0 || fd >= 3) return fd;
    const int moved = fcntl(fd, F_DUPFD_CLOEXEC, 3);
    const int saved_errno = errno;
    (void)close(fd);
    errno = saved_errno;
    return moved;
}

}  // namespace

// Instrumentation-only namespace; never exported in release builds (NDEBUG).
extern "C" JNIEXPORT jint JNICALL
Java_io_github_kkkhs_pocketrun_Chapter9HoldTestNative_nativePidfdOpen(JNIEnv* env, jclass, jint pid) {
    if (pid <= 1 || pid == getpid()) {
        Throw(env, "java/lang/IllegalArgumentException", "Test pidfd requires a non-self process PID.");
        return -1;
    }
    const int fd = MoveAboveStdio(static_cast<int>(syscall(__NR_pidfd_open, pid, 0U)));
    if (fd < 0) ThrowIoErrno(env, "test pidfd_open");
    return fd;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_kkkhs_pocketrun_Chapter9HoldTestNative_nativePidfdSendSignal(
    JNIEnv* env, jclass, jint fd, jint signal_number) {
    if (fd < 3 || (signal_number != SIGSTOP && signal_number != SIGCONT)) {
        Throw(env, "java/lang/IllegalArgumentException", "Test pidfd only allows STOP/CONT on an owned descriptor.");
        return JNI_FALSE;
    }
    if (syscall(__NR_pidfd_send_signal, fd, signal_number, nullptr, 0U) == 0) return JNI_TRUE;
    if (errno != ESRCH) ThrowIoErrno(env, "test pidfd_send_signal");
    return JNI_FALSE;  // Caller may interpret ESRCH as gone only after proving the original identity.
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_kkkhs_pocketrun_Chapter9HoldTestNative_nativePidfdClose(JNIEnv* env, jclass, jint fd) {
    if (fd < 3) {
        Throw(env, "java/lang/IllegalArgumentException", "Test pidfd descriptor is invalid.");
        return;
    }
    // The test relinquishes ownership before this one-shot close; never retry a reused FD after EINTR.
    if (syscall(SYS_close, fd) != 0) ThrowIoErrno(env, "test pidfd close");
}
#endif
