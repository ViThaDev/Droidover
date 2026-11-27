#!/usr/bin/env python3
"""Exercise the production Quartz PDF bridge using asymmetric, rotated fixtures."""
from pathlib import Path
import subprocess, tempfile, sys
root=Path(__file__).resolve().parents[1]
source=(root/'runtime/src/cocoa_bridge.mm').read_text()
bridge=source[source.index('struct MacApkPdfDoc {'):source.index('// Native macOS Share Sheet (NSSharingServicePicker)')]
def fixture(rotation):
    stream=b'1 0 0 rg 10 200 20 20 re f\n0 0 1 rg 90 20 20 20 re f\n'
    objects=[b'<< /Type /Catalog /Pages 2 0 R >>',b'<< /Type /Pages /Kids [3 0 R] /Count 1 >>',f'<< /Type /Page /Parent 2 0 R /MediaBox [10 20 110 220] /Rotate {rotation} /Resources << >> /Contents 4 0 R >>'.encode(),b'<< /Length '+str(len(stream)).encode()+b' >>\nstream\n'+stream+b'endstream']
    data=b'%PDF-1.4\n'; offsets=[0]
    for i,obj in enumerate(objects,1):
        offsets.append(len(data)); data+=f'{i} 0 obj\n'.encode()+obj+b'\nendobj\n'
    xref=len(data); data+=b'xref\n0 5\n0000000000 65535 f \n'
    for off in offsets[1:]: data+=f'{off:010d} 00000 n \n'.encode()
    return data+f'trailer\n<< /Root 1 0 R /Size 5 >>\nstartxref\n{xref}\n%%EOF\n'.encode()
harness=r'''
#include <cassert>
#include <cstring>
#include <cstdio>
#include <vector>
int main(int argc, char** argv) {
  int fd = open(argv[1], O_RDONLY); assert(fd >= 0);
  if(argc == 4 && strcmp(argv[2],"document")==0) {
    void* doc=CocoaOpenPdfDocument(fd); assert(doc); close(fd);
    for(int page=0;page<CocoaGetPdfPageCount(doc);++page) {
      int pw=CocoaGetPdfPageWidth(doc,page), ph=CocoaGetPdfPageHeight(doc,page);
      int w=1000, h=(int)ceil(1000.0*ph/pw);
      std::vector<uint32_t> out(w*h,0xffffffff);
      float scale=1000.0f/pw;
      float m[9]={scale,0,0,0,scale,0,0,0,1};
      assert(CocoaRenderPdfPage(doc,page,w,h,out.data(),m,0,0,w,h,1));
      char path[4096]; snprintf(path,sizeof(path),"%s/page-%d.ppm",argv[3],page+1);
      FILE* f=fopen(path,"wb");assert(f);fprintf(f,"P6\n%d %d\n255\n",w,h);
      for(auto pixel:out) { unsigned char rgb[3]={(unsigned char)(pixel>>16),(unsigned char)(pixel>>8),(unsigned char)pixel};fwrite(rgb,1,3,f); }
      fclose(f);
    }
    CocoaClosePdfDocument(doc);return 0;
  }
  lseek(fd, 7, SEEK_SET);
  void* doc = CocoaOpenPdfDocument(fd); assert(doc);
  assert(lseek(fd, 0, SEEK_CUR) == 7); close(fd);
  assert(CocoaGetPdfPageCount(doc) == 1);
  const int w = CocoaGetPdfPageWidth(doc, 0), h = CocoaGetPdfPageHeight(doc, 0);
  int rotation = atoi(argv[2]);
  assert(w == ((rotation % 180) ? 200 : 100));
  assert(h == ((rotation % 180) ? 100 : 200));
  std::vector<uint32_t> pixels(w*h, 0xffffffff);
  float m[9] = {1,0,0,0,1,0,0,0,1};
  assert(CocoaRenderPdfPage(doc,0,w,h,pixels.data(),m,0,0,w,h,1));
  auto p=[&](int x,int y){return pixels[y*w+x];};
  int rx=10, ry=10, bx=w-10, by=h-10;
  if(rotation==90) { rx=w-10; ry=10; bx=10; by=h-10; }
  if(rotation==180) { rx=w-10; ry=h-10; bx=10; by=10; }
  if(rotation==270) { rx=10; ry=h-10; bx=w-10; by=10; }
  if(p(rx,ry)!=0xffff0000 || p(bx,by)!=0xff0000ff) {
    fprintf(stderr,"rotation %d unexpected corner colors %08x %08x\n",rotation,p(rx,ry),p(bx,by)); fprintf(stderr,"corners: %08x %08x %08x %08x\n",p(10,10),p(w-10,10),p(10,h-10),p(w-10,h-10)); return 1;
  }
  std::fill(pixels.begin(),pixels.end(),0xff00ff00);
  m[0]=m[4]=2; m[2]=m[5]=5;
  assert(CocoaRenderPdfPage(doc,0,w,h,pixels.data(),m,5,5,w-5,h-5,1));
  assert(p(0,0)==0xff00ff00 && p(w-1,h-1)==0xff00ff00);
  if(rotation==0) { assert(p(20,20)==0xffff0000); assert(p(50,50)==0xff00ff00); }
  assert(!CocoaRenderPdfPage(doc,0,w,h,pixels.data(),m,-1,0,w,h,1));
  CocoaClosePdfDocument(doc);
  printf("PDF rotation %d, origin, transform, clip and descriptor-position checks passed\n",rotation);
}
'''
with tempfile.TemporaryDirectory(prefix='droidover-pdf-') as tmp:
    p=Path(tmp); (p/'check.mm').write_text('#import <Foundation/Foundation.h>\n#import <CoreGraphics/CoreGraphics.h>\n#include <sys/stat.h>\n#include <unistd.h>\n#include <fcntl.h>\n#include <cmath>\n#include <algorithm>\n'+bridge+harness)
    subprocess.run(['clang++','-std=c++20','-fobjc-arc','-framework','Foundation','-framework','CoreGraphics',str(p/'check.mm'),'-o',str(p/'check')],check=True)
    if len(sys.argv) == 3:
        output=Path(sys.argv[2]);output.mkdir(parents=True,exist_ok=True)
        subprocess.run([str(p/'check'),sys.argv[1],"document",str(output)],check=True)
    for rotation in (0,90,180,270):
        path=p/f'page-{rotation}.pdf';path.write_bytes(fixture(rotation))
        subprocess.run([str(p/'check'),str(path),str(rotation)],check=True)
