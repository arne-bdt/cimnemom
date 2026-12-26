/*
 * The matrix library of PowSyBl was built for the C library glibc. It uses its locks only if this function exists, because old versions of glibc
 * have it only in programs with threads. The C library of Alpine Linux does not have it. Then two calculations at the same time stop the process.
 */
#include <pthread.h>

int __pthread_key_create(pthread_key_t *key, void (*destructor)(void *)) {
    return pthread_key_create(key, destructor);
}
