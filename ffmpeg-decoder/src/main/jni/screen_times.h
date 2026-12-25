// When a picture is to appear on the screen, and when it did. Android's NDK has no call for either on a
// window drawn to by the processor (only through OpenGL or Vulkan), but every window carries the function
// those use: the start of ANativeWindow is fixed, as graphics drivers built apart from Android rely on it
// (checked against Android 11's and 16's system/window.h). Nitrate's own code; the numbers are Android's.
#pragma once
#include <android/native_window.h>
#include <stdint.h>

namespace screen_times {

constexpr int64_t kAuto = INT64_MIN;
constexpr int64_t kPending = -2;
constexpr int64_t kUnknown = -1;

enum { kSetBufferCount = 4, kSetTimestamp = 7, kNextFrameId = 24, kEnableFrameTimes = 25, kFrameTimes = 27 };
enum { kSupportsPresent = 18 };

struct Window {
    int magic;
    int version;  // sizeof(ANativeWindow)
    void *reserved[4];
    void (*incRef)(void *);
    void (*decRef)(void *);
    uint32_t flags;
    int minSwapInterval;
    int maxSwapInterval;
    float xdpi;
    float ydpi;
    intptr_t oem[4];
    int (*setSwapInterval)(ANativeWindow *, int);
    void *dequeueBufferOld;
    void *lockBufferOld;
    void *queueBufferOld;
    int (*query)(const ANativeWindow *, int, int *);
    int (*perform)(ANativeWindow *, int, ...);
};

inline const Window *of(ANativeWindow *window) {
    const Window *w = reinterpret_cast<const Window *>(window);
    constexpr int magic = ('_' << 24) | ('w' << 16) | ('n' << 8) | 'd';
    return w->magic == magic && w->version >= static_cast<int>(sizeof(Window)) && w->perform && w->query ? w : nullptr;
}

// Room for this many pictures: on the screen, waiting for it and being drawn.
inline bool setRoom(ANativeWindow *window, size_t pictures) {
    const Window *w = of(window);
    return w && w->perform(window, kSetBufferCount, pictures) == 0;
}

// The next picture drawn is for this moment (System.nanoTime), or as soon as there's room: kAuto.
inline bool setTime(ANativeWindow *window, int64_t ns) {
    const Window *w = of(window);
    return w && w->perform(window, kSetTimestamp, ns) == 0;
}

// The number the next picture drawn will have, 0 when it can't be followed.
inline int64_t nextFrame(ANativeWindow *window) {
    const Window *w = of(window);
    uint64_t id = 0;
    if (!w || w->perform(window, kEnableFrameTimes, 1) != 0) return 0;
    return w->perform(window, kNextFrameId, &id) == 0 ? static_cast<int64_t>(id) : 0;
}

// When that picture appeared; kPending: not yet, or never; kUnknown: Android has forgotten it or can't say.
inline int64_t shownAt(ANativeWindow *window, int64_t frame) {
    const Window *w = of(window);
    if (!w) return kUnknown;
    int present = 0;
    if (w->query(window, kSupportsPresent, &present) != 0) present = 0;
    int64_t latched = kPending, shown = kPending;
    int64_t *none = nullptr;
    int r = w->perform(window, kFrameTimes, static_cast<uint64_t>(frame), none, none, &latched, none, none, none,
                       present ? &shown : none, none, none);
    if (r != 0) return kUnknown;
    // Without the screen's own time, when the system took the picture to show it: a refresh or so before.
    return present && shown != kUnknown ? shown : latched;
}

}  // namespace screen_times
