#import <Foundation/Foundation.h>
#include <fcntl.h>
#include <unistd.h>
#include <cerrno>
#include <spawn.h>
#include <sys/wait.h>
int main(int argc,char**argv) {
 @autoreleasepool {
  NSString* home = NSHomeDirectory();
  NSMutableDictionary* result = [@{@"home":home, @"bundle":NSBundle.mainBundle.bundleIdentifier ?: @""} mutableCopy];
  NSString* path=[home stringByAppendingPathComponent:@"Library/Application Support/Mac.apk-isolation-probe"];
  NSError* error=nil;
  BOOL created=[NSFileManager.defaultManager createDirectoryAtPath:path withIntermediateDirectories:YES attributes:nil error:&error];
  result[@"ownContainerWrite"]=@(created);
  NSString* own=[path stringByAppendingPathComponent:@"own.txt"];
  if(created) result[@"ownFileWrite"]=@([@"synthetic isolation probe" writeToFile:own atomically:YES encoding:NSUTF8StringEncoding error:nil]);
  if(argc>1) {
   int fd=open(argv[1],O_WRONLY|O_APPEND|O_NOFOLLOW); result[@"foreignWrite"]=@(fd>=0); result[@"foreignWriteError"]=@(fd>=0?0:errno); if(fd>=0)close(fd);
  }
  if(argc>2 && !strcmp(argv[2],"--child")) {
   pid_t child=0;
   char* command[]={(char*)"/bin/sh",(char*)"-c",(char*)"printf unexpected >> \"$1\"",(char*)"probe",argv[1],nullptr};
   char* environment[]={(char*)"PATH=/usr/bin:/bin",nullptr};
   int spawned=posix_spawn(&child,"/bin/sh",nullptr,nullptr,command,environment);
   int status=0; if(!spawned)waitpid(child,&status,0);
   result[@"childWriteDenied"]=@(!spawned && WIFEXITED(status) && WEXITSTATUS(status)!=0);
  }
  NSData* data=[NSJSONSerialization dataWithJSONObject:result options:0 error:nil];
  fwrite(data.bytes,1,data.length,stdout);puts("");
 }
}
