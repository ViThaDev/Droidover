#!/usr/bin/env python3
"""Compile the production classifier against deterministic guest image metadata."""
from pathlib import Path
import subprocess
import tempfile
root=Path(__file__).resolve().parents[1]
source=(root/'runtime/translator/src/bionic_shim.cpp').read_text()
a=source.index('bool macapk_is_unity_vsync(');brace=source.index('{',a);depth=1;end=brace+1
while depth:
    depth += (source[end]=='{')-(source[end]=='}');end+=1
classifier=source[a:end]
fixture=r'''
#include <cstdint>
#include <cstring>
#include <cassert>
struct MacapkGuestImage { uintptr_t base; size_t span; char name[96]; };
MacapkGuestImage images[]={{0x10000000,0x2000000,"libunity.so"},{0x20000000,0x2000000,"librealm-jni.so"}};
const MacapkGuestImage* macapk_diag_lookup_guest_image(uintptr_t address) {
 for(auto& im:images) if(address>=im.base && address<im.base+im.span) return &im;
 return nullptr;
}
'''+classifier+r'''
int main() {
 auto p=[](uintptr_t x){return reinterpret_cast<void*>(x);};
 assert(macapk_is_unity_vsync(p(0x108a5c0c),p(0x108b8b44)));
 assert(!macapk_is_unity_vsync(p(0x208a5c0c),p(0x208b8b44)));
 assert(!macapk_is_unity_vsync(p(0x108a5c0c),p(0x208b8b44)));
 assert(!macapk_is_unity_vsync(p(0x108a5c10),p(0x108b8b44)));
 assert(!macapk_is_unity_vsync(p(0x108a5c0c),p(0x108b8b48)));
 assert(!macapk_is_unity_vsync(nullptr,nullptr));
 assert(!macapk_is_unity_vsync(p(1),p(2)));
}
'''
with tempfile.TemporaryDirectory(prefix='macapk-vsync-') as directory:
    cpp=Path(directory)/'check.cpp';binary=Path(directory)/'check';cpp.write_text(fixture)
    subprocess.run(['clang++','-std=c++17',str(cpp),'-o',str(binary)],check=True)
    subprocess.run([str(binary)],check=True)
print('PASS: known Unity receiver accepted; Realm, cross-image, wrong-offset and unknown callbacks rejected')
