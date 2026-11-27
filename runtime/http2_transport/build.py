#!/usr/bin/env python3
"""Build isolated HTTP/2 dependency jar and compile-only-ABI guest adapter resources."""
import hashlib,json,os,pathlib,subprocess,sys,zipfile,shutil
root=pathlib.Path(__file__).resolve().parent
out=pathlib.Path(sys.argv[1]).resolve(); resources=pathlib.Path(sys.argv[2]).resolve()
jdk=pathlib.Path(os.environ.get('JAVA_HOME','/opt/homebrew/opt/openjdk@21'))
work=out/'.http2-build';shutil.rmtree(work,ignore_errors=True);work.mkdir(parents=True)
lock=json.loads((root/'deps4/lock.json').read_text())
production=['okhttp-4.12.0.jar','okio-jvm-3.6.0.jar','kotlin-stdlib-1.9.10.jar','kotlin-stdlib-jdk8-1.9.10.jar','kotlin-stdlib-jdk7-1.9.10.jar','annotations-13.0.jar']
deps=[]
for name in production:
 p=root/'deps4'/name
 if hashlib.sha256(p.read_bytes()).hexdigest()!=lock[name]['sha256']: raise SystemExit('HTTP/2 dependency checksum mismatch: '+name)
 deps.append(p)
def compile(sources,dest,cp=None):
 dest.mkdir(parents=True,exist_ok=True)
 cmd=[str(jdk/'bin/javac'),'--release','21','-d',str(dest)]
 if cp: cmd+=['-cp',cp]
 subprocess.run(cmd+[str(p) for p in sources],check=True)
compile(root.joinpath('src').rglob('*.java'),work/'host',os.pathsep.join(map(str,deps)))
# Dependencies are not placed on either the Android or account-worker classpath.
def host_platform(data):
 # The isolated stack executes on OpenJDK even when Boot sets Android-facing
 # VM properties for APKs. Change only this private copy's isAndroid() probe.
 import struct
 u2=lambda at:struct.unpack_from('>H',data,at)[0]
 u4=lambda at:struct.unpack_from('>I',data,at)[0]
 pool={}; at=10; index=1
 while index<u2(8):
  tag=data[at];at+=1
  if tag==1:
   n=u2(at);at+=2;pool[index]=data[at:at+n].decode('utf-8',errors='replace');at+=n
  elif tag in (3,4):at+=4
  elif tag in (5,6):at+=8;index+=1
  elif tag in (7,8,16,19,20):at+=2
  elif tag in (9,10,11,12,17,18):at+=4
  elif tag==15:at+=3
  else:raise ValueError('Unknown constant pool entry')
  index+=1
 at+=6;at+=2+u2(at)*2
 def skip_members(at,patch):
  count=u2(at);at+=2;hits=[]
  for _ in range(count):
   name=pool[u2(at+2)];desc=pool[u2(at+4)];attrs=u2(at+6);at+=8
   for _ in range(attrs):
    start=at;kind=pool[u2(at)];size=u4(at+2);at+=6+size
    if patch and name=='isAndroid' and desc=='()Z' and kind=='Code':
     # Fresh Code attribute: iconst_0; ireturn. No exception/stack-map entries.
     body=struct.pack('>HHI',1,1,2)+bytes([3,172])+struct.pack('>HH',0,0)
     hits.append((start,at,data[start:start+2]+struct.pack('>I',len(body))+body))
  return at,hits
 at,_=skip_members(at,False);at,hits=skip_members(at,True)
 if len(hits)!=1:raise ValueError('Pinned OkHttp host-platform ABI changed')
 start,end,replacement=hits[0]
 return data[:start]+replacement+data[end:]
class DeterministicZip(zipfile.ZipFile):
 def writestr(self,name,data):
  info=zipfile.ZipInfo(name,(1980,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED;info.external_attr=0o644<<16
  super().writestr(info,data)
with DeterministicZip(out/'macapk-http2.jar','w',zipfile.ZIP_DEFLATED) as target:
 seen=set()
 for jar in deps:
  with zipfile.ZipFile(jar) as source:
   for name in source.namelist():
    if name.endswith('/') or name in seen or name.upper().startswith('META-INF/') and name.upper().endswith(('.SF','.RSA','.DSA','MANIFEST.MF')): continue
    seen.add(name)
    data=source.read(name)
    if name=='okhttp3/internal/platform/Platform$Companion.class':data=host_platform(data)
    target.writestr(name,data)
 for p in (work/'host').rglob('*.class'):target.writestr(p.relative_to(work/'host').as_posix(),p.read_bytes())
compile(root.joinpath('api').rglob('*.java'),work/'api')
compile(root.joinpath('adapter').rglob('*.java'),work/'adapter',str(work/'api'))
dest=resources/'com/macapk/cronet-adapter';shutil.rmtree(dest,ignore_errors=True)
shutil.copytree(work/'adapter',dest)
print('Built isolated HTTP/2 jar and guest adapter (compile-only API excluded).')
