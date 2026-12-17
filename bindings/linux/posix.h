/* jextract run on Windows takes the host's width for C long (32 bits) even when the target is Linux (64 bits), and
 * says nothing. So the two long-based types mman.h uses are spelled as long long here, after asserting it is the same
 * width on the target: if that were ever untrue, generation fails instead of writing a wrong binding. */
#define _GNU_SOURCE
#define __GLIBC__ 2
#define __GLIBC_MINOR__ 34
#include <sys/types.h>
_Static_assert(sizeof(size_t) == sizeof(unsigned long long), "size_t");
_Static_assert(sizeof(__off_t) == sizeof(long long), "off_t");
typedef unsigned long long size64;
typedef long long off64;
#define size_t size64
#define __off_t off64
#include <sys/mman.h>
