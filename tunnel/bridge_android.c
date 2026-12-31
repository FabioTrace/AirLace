#include <jni.h>
#include <stdlib.h>
#include "_cgo_export.h"
#define JNI(name) JNIEXPORT JNICALL Java_br_app_wifilivresp_LinkCore_##name
jstring JNI(keys)(JNIEnv *env, jclass klass) {
    char *k = LKKeys();
    jstring result = (*env)->NewStringUTF(env,k);
    free(k);
    return result;
}
jboolean JNI(start)(JNIEnv *env, jclass klass, jint fd, jlong net, jstring address, jstring priv, jstring peers) {
    const char *a=(*env)->GetStringUTFChars(env,address,NULL);
    const char *k=(*env)->GetStringUTFChars(env,priv,NULL);
    const char *p=(*env)->GetStringUTFChars(env,peers,NULL);
    int status=LKStart(fd,net,(char*)a,(char*)k,(char*)p);
    (*env)->ReleaseStringUTFChars(env,address,a);
    (*env)->ReleaseStringUTFChars(env,priv,k);
    (*env)->ReleaseStringUTFChars(env,peers,p);
    return status;
}
jboolean JNI(peer)(JNIEnv *env,jclass klass,jint slot,jstring pub) {
    const char *p=(*env)->GetStringUTFChars(env,pub,NULL);
    int status=LKPeer(slot,(char*)p);
    (*env)->ReleaseStringUTFChars(env,pub,p);
    return status;
}
jboolean JNI(alive)(JNIEnv *env,jclass klass) {return LKAlive();}
void JNI(stop)(JNIEnv *env,jclass klass) {LKStop();}
