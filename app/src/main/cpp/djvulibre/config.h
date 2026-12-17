/* Hand-written configuration for building libdjvu with the Android NDK (and for host tests). */
#ifndef DJVU_CONFIG_H
#define DJVU_CONFIG_H
#define AUTOCONF 1
#define HAVE_STRERROR 1
#define NEED_DECODER_ONLY 0
#define DIR_DATADIR "/system/usr/share"
#define UNIX 1
#define HAVE_NAMESPACES 1
#define HAVE_STDINCLUDES 1
#define HAVE_EXCEPTIONS 1
#define HAVE_PTHREAD 1
#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_UNISTD_H 1
#define HAVE_DIRENT_H 1
#define HAVE_SYS_TIME_H 1
#define HAVE_LONG_LONG_INT 1
#define HAVE_MBSTATE_T 1
#define HAVE_INTEL_ATOMIC_BUILTINS 1
#define HAS_WCHAR 1
#define HAS_WCTYPE 1
#define HAS_MBSTATE 1
#define HAS_MEMMAP 1
#define HAS_DJVU_PROGRESS_CALLBACKS 1
#endif
