// LD_PRELOAD malloc tracer: live bytes per call stack, dumped every MTRACE_EVERY seconds to $MTRACE_OUT.<n>.
// Build: gcc -O2 -shared -fPIC -o libmtrace.so mtrace.c -ldl -lpthread
#define _GNU_SOURCE
#include <dlfcn.h>
#include <execinfo.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

extern void *__libc_malloc(size_t);
extern void __libc_free(void *);
extern void *__libc_calloc(size_t, size_t);
extern void *__libc_realloc(void *, size_t);
extern void *__libc_memalign(size_t, size_t);

#define DEPTH 24
#define PTR_BITS 23 /* 8M slots */
#define PTR_SLOTS (1u << PTR_BITS)
#define STK_BITS 18
#define STK_SLOTS (1u << STK_BITS)

typedef struct { uintptr_t ptr; uint32_t size; uint32_t stack; } Ent; /* ptr 0 = empty, 1 = tombstone */
typedef struct { uint64_t hash; int64_t live; int64_t count; int64_t total; int depth; void *pc[DEPTH]; } Stk;

static Ent *ptrs;
static Stk *stks;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static __thread int busy;
static int ready;
static int64_t live_total;

static uint64_t mix(uint64_t x) { x ^= x >> 33; x *= 0xff51afd7ed558ccdULL; x ^= x >> 33; x *= 0xc4ceb9fe1a85ec53ULL; x ^= x >> 33; return x; }

static uint32_t stack_id(void **pc, int n) {
    uint64_t h = 1469598103934665603ULL;
    for (int i = 0; i < n; i++) h = mix(h ^ (uint64_t)pc[i]);
    if (!h) h = 1;
    uint32_t i = h & (STK_SLOTS - 1);
    for (;;) {
        Stk *s = &stks[i];
        if (s->hash == h && s->depth == n) return i;
        if (!s->hash) { s->hash = h; s->depth = n; memcpy(s->pc, pc, n * sizeof(void *)); return i; }
        i = (i + 1) & (STK_SLOTS - 1);
    }
}

static void record(void *p, size_t size) {
    if (!p || !ready || busy) return;
    busy = 1;
    void *pc[DEPTH + 2];
    int n = backtrace(pc, DEPTH + 2);
    n = n > 2 ? n - 2 : 0; /* drop record + the wrapper */
    pthread_mutex_lock(&lock);
    uint32_t st = stack_id(pc + 2, n);
    stks[st].live += size; stks[st].count++; stks[st].total += size;
    live_total += size;
    uint32_t i = mix((uintptr_t)p) & (PTR_SLOTS - 1);
    while (ptrs[i].ptr > 1) i = (i + 1) & (PTR_SLOTS - 1);
    ptrs[i].ptr = (uintptr_t)p; ptrs[i].size = size > 0xffffffffu ? 0xffffffffu : size; ptrs[i].stack = st;
    pthread_mutex_unlock(&lock);
    busy = 0;
}

static void forget(void *p) {
    if (!p || !ready) return;
    pthread_mutex_lock(&lock);
    uint32_t i = mix((uintptr_t)p) & (PTR_SLOTS - 1);
    while (ptrs[i].ptr) {
        if (ptrs[i].ptr == (uintptr_t)p) {
            stks[ptrs[i].stack].live -= ptrs[i].size; stks[ptrs[i].stack].count--;
            live_total -= ptrs[i].size;
            ptrs[i].ptr = 1;
            break;
        }
        i = (i + 1) & (PTR_SLOTS - 1);
    }
    pthread_mutex_unlock(&lock);
}

void *malloc(size_t n) { void *p = __libc_malloc(n); record(p, n); return p; }
void free(void *p) { forget(p); __libc_free(p); }
void *calloc(size_t a, size_t b) { void *p = __libc_calloc(a, b); record(p, a * b); return p; }
void *realloc(void *o, size_t n) { forget(o); void *p = __libc_realloc(o, n); record(p, n); return p; }
void *memalign(size_t a, size_t n) { void *p = __libc_memalign(a, n); record(p, n); return p; }
void *aligned_alloc(size_t a, size_t n) { void *p = __libc_memalign(a, n); record(p, n); return p; }
int posix_memalign(void **out, size_t a, size_t n) { void *p = __libc_memalign(a, n); if (!p) return 12; *out = p; record(p, n); return 0; }
void *valloc(size_t n) { void *p = __libc_memalign(4096, n); record(p, n); return p; }

static int cmp(const void *a, const void *b);
static int cmp(const void *a, const void *b) { int64_t x = stks[*(uint32_t *)a].live, y = stks[*(uint32_t *)b].live; return x < y ? 1 : x > y ? -1 : 0; }

static void put(int fd, const char *fmt, ...) __attribute__((format(printf, 2, 3)));
#include <stdarg.h>
#include <fcntl.h>
static void put(int fd, const char *fmt, ...) {
    char b[4096];
    va_list ap; va_start(ap, fmt);
    int n = vsnprintf(b, sizeof b, fmt, ap);
    va_end(ap);
    if (n > 0) { ssize_t w = write(fd, b, n < (int)sizeof b ? n : (int)sizeof b - 1); (void)w; }
}

/* the top stacks are copied under the lock; the file is written with plain syscalls after it (no stdio: exit() holds
   the stdio list lock while it frees) */
#define TOP 3000
static Stk top[TOP];
static uint32_t idx[STK_SLOTS];
static void dump(int k) {
    char name[512];
    const char *out = getenv("MTRACE_OUT");
    snprintf(name, sizeof name, "%s.%d", out ? out : "/tmp/mtrace", k);
    busy = 1;
    pthread_mutex_lock(&lock);
    uint32_t m = 0;
    for (uint32_t i = 0; i < STK_SLOTS; i++) if (stks[i].hash && stks[i].live > 0) idx[m++] = i;
    int64_t live = live_total;
    pthread_mutex_unlock(&lock);
    qsort(idx, m, sizeof idx[0], cmp); /* reads live values without the lock: good enough for ordering */
    uint32_t n = m < TOP ? m : TOP;
    pthread_mutex_lock(&lock);
    for (uint32_t j = 0; j < n; j++) top[j] = stks[idx[j]];
    pthread_mutex_unlock(&lock);
    int fd = open(name, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd >= 0) {
        struct timespec ts; clock_gettime(CLOCK_REALTIME, &ts);
        put(fd, "time_ms %.1f live %lld stacks %u\n", ts.tv_sec * 1e3 + ts.tv_nsec / 1e6, (long long)live, m);
        for (uint32_t j = 0; j < n; j++) {
            char line[2048]; int len = snprintf(line, sizeof line, "S %lld %lld", (long long)top[j].live, (long long)top[j].count);
            for (int d = 0; d < top[j].depth && len < (int)sizeof line - 24; d++) len += snprintf(line + len, sizeof line - len, " %p", top[j].pc[d]);
            line[len++] = '\n';
            ssize_t w = write(fd, line, len); (void)w;
        }
        int maps = open("/proc/self/maps", O_RDONLY);
        if (maps >= 0) {
            static char buf[1 << 20]; ssize_t r; size_t used = 0;
            while ((r = read(maps, buf + used, sizeof buf - used - 1)) > 0) used += r;
            close(maps);
            buf[used] = 0;
            for (char *l = buf; *l;) { char *e = strchr(l, '\n'); if (!e) break; put(fd, "M %.*s\n", (int)(e - l), l); l = e + 1; }
        }
        close(fd);
    }
    busy = 0;
}

static void *dumper(void *arg) {
    (void)arg;
    busy = 1;
    const char *e = getenv("MTRACE_EVERY");
    int every = e ? atoi(e) : 5;
    for (int k = 1;; k++) { sleep(every); dump(k); }
    return 0;
}

__attribute__((constructor)) static void init(void) {
    busy = 1;
    ptrs = mmap(0, sizeof(Ent) * (size_t)PTR_SLOTS, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS | MAP_NORESERVE, -1, 0);
    stks = mmap(0, sizeof(Stk) * (size_t)STK_SLOTS, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS | MAP_NORESERVE, -1, 0);
    void *pc[4];
    backtrace(pc, 4); /* loads libgcc_s now */
    ready = 1;
    pthread_t t;
    pthread_create(&t, 0, dumper, 0);
    busy = 0;
}
