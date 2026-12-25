#define _GNU_SOURCE
#include <jni.h>
#include <stdlib.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <signal.h>
#include <errno.h>
#include <string.h>
#include <stdint.h>
#include <termios.h>
static char **strings(JNIEnv *e,jobjectArray a){jsize n=(*e)->GetArrayLength(e,a);char **v=calloc(n+1,sizeof(char*));for(int i=0;i<n;i++){jstring s=(*e)->GetObjectArrayElement(e,a,i);const char *p=(*e)->GetStringUTFChars(e,s,0);v[i]=strdup(p);(*e)->ReleaseStringUTFChars(e,s,p);}return v;}
static void free_strings(char **v){if(!v)return;for(size_t i=0;v[i];i++)free(v[i]);free(v);}
JNIEXPORT jlong JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeStart(JNIEnv*e,jclass c,jobjectArray ja,jobjectArray je,jstring jc,jint rows,jint cols){char **av=strings(e,ja),**ev=strings(e,je);const char *wd=(*e)->GetStringUTFChars(e,jc,0);int m=posix_openpt(O_RDWR|O_NOCTTY|O_CLOEXEC);if(m<0){(*e)->ReleaseStringUTFChars(e,jc,wd);free_strings(av);free_strings(ev);return -1;}grantpt(m);unlockpt(m);char *name=ptsname(m);pid_t p=fork();if(p==0){setsid();int s=open(name,O_RDWR);ioctl(s,TIOCSCTTY,0);dup2(s,0);dup2(s,1);dup2(s,2);if(s>2)close(s);close(m);for(int fd=3;fd<1024;fd++)close(fd);chdir(wd);struct winsize w={.ws_row=rows,.ws_col=cols};ioctl(0,TIOCSWINSZ,&w);execve(av[0],av,ev);_exit(127);}(*e)->ReleaseStringUTFChars(e,jc,wd);free_strings(av);free_strings(ev);if(p<0){close(m);return -1;}return ((jlong)p<<32)|(uint32_t)m;}
JNIEXPORT jint JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeRead(JNIEnv*e,jclass c,jint fd,jbyteArray b){jbyte*p=(*e)->GetByteArrayElements(e,b,0);int n;do{n=read(fd,p,(*e)->GetArrayLength(e,b));}while(n<0&&errno==EINTR);if(n>0)(*e)->ReleaseByteArrayElements(e,b,p,0);else (*e)->ReleaseByteArrayElements(e,b,p,JNI_ABORT);return n;}
JNIEXPORT jint JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeWrite(JNIEnv*e,jclass c,jint fd,jbyteArray b){jbyte*p=(*e)->GetByteArrayElements(e,b,0);int total=(*e)->GetArrayLength(e,b),off=0;while(off<total){int n=write(fd,p+off,total-off);if(n<0&&errno==EINTR)continue;if(n<=0)break;off+=n;}int n=off;(*e)->ReleaseByteArrayElements(e,b,p,JNI_ABORT);return n;}
JNIEXPORT void JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeResize(JNIEnv*e,jclass c,jint fd,jint r,jint co){struct winsize w={.ws_row=r,.ws_col=co};ioctl(fd,TIOCSWINSZ,&w);}
JNIEXPORT void JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeClose(JNIEnv*e,jclass c,jint fd){close(fd);}
JNIEXPORT void JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeKill(JNIEnv*e,jclass c,jint p,jint s){if(p<=0)return;int status;pid_t r=waitpid(p,&status,WNOHANG);if(r==p|| (r<0&&errno==ECHILD))return;kill(-p,s);kill(p,s);for(int i=0;i<20;i++){r=waitpid(p,&status,WNOHANG);if(r==p||(r<0&&errno==ECHILD))return;usleep(25000);}kill(-p,SIGKILL);kill(p,SIGKILL);while(waitpid(p,&status,0)<0&&errno==EINTR){}}
JNIEXPORT jboolean JNICALL Java_com_offtec_claudeterminal_TerminalSession_nativeAlive(JNIEnv*e,jclass c,jint p){if(p<=0)return JNI_FALSE;int status;pid_t r=waitpid(p,&status,WNOHANG);if(r==0)return JNI_TRUE;return JNI_FALSE;}
