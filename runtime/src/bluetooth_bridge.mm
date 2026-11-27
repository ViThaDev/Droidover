// macOS Bluetooth transports for the Android framework. No Sony protocol here.
#import <Foundation/Foundation.h>
#import <IOBluetooth/IOBluetooth.h>
#import <CoreBluetooth/CoreBluetooth.h>
#include <jni.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <vector>

namespace {
JavaVM* vm;
jclass bridge;
jmethodID eventMethod;
CFRunLoopRef bluetoothLoop;
dispatch_queue_t bluetoothCallbacks;
void Main(void (^block)(void)) {
    // App initialization precedes AppKit's event loop. Waiting for the Cocoa
    // main queue here deadlocks boot; Bluetooth owns a dedicated runloop.
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        bluetoothCallbacks=dispatch_queue_create("org.macapk.bluetooth.callbacks",DISPATCH_QUEUE_SERIAL);
        dispatch_semaphore_t ready=dispatch_semaphore_create(0);
        NSThread* worker=[[NSThread alloc] initWithBlock:^{
            @autoreleasepool {
                [NSThread currentThread].name=@"macapk-bluetooth";
                bluetoothLoop=CFRunLoopGetCurrent(); CFRetain(bluetoothLoop);
                [[NSRunLoop currentRunLoop] addPort:[NSMachPort port] forMode:NSDefaultRunLoopMode];
                dispatch_semaphore_signal(ready);
                for (;;) {
                    @autoreleasepool {
                        [[NSRunLoop currentRunLoop] runMode:NSDefaultRunLoopMode beforeDate:[NSDate distantFuture]];
                    }
                }
            }
        }];
        [worker start]; dispatch_semaphore_wait(ready,DISPATCH_TIME_FOREVER);
    });
    if (CFRunLoopGetCurrent()==bluetoothLoop) { block(); return; }
    dispatch_semaphore_t finished=dispatch_semaphore_create(0);
    CFRunLoopPerformBlock(bluetoothLoop,kCFRunLoopDefaultMode,^{ @autoreleasepool { block(); } dispatch_semaphore_signal(finished); });
    CFRunLoopWakeUp(bluetoothLoop); dispatch_semaphore_wait(finished,DISPATCH_TIME_FOREVER);
}
NSString* String(JNIEnv* e, jstring s) {
    if (!s) return @"";
    const char* p=e->GetStringUTFChars(s,nullptr);
    NSString* result=p ? [NSString stringWithUTF8String:p] : @"";
    if (p) e->ReleaseStringUTFChars(s,p);
    return result;
}
jstring JString(JNIEnv* e, NSString* s) { return s ? e->NewStringUTF(s.UTF8String) : nullptr; }
jobjectArray Strings(JNIEnv* e, NSArray<NSString*>* strings) {
    auto result=e->NewObjectArray((jsize)strings.count,e->FindClass("java/lang/String"),nullptr);
    for (NSUInteger i=0;i<strings.count;i++) {
        jstring s=JString(e,strings[i]); e->SetObjectArrayElement(result,i,s); e->DeleteLocalRef(s);
    }
    return result;
}
void Event(jlong id, int kind, NSString* key=nil, NSString* detail=nil, NSData* value=nil, int status=0) {
    if (!vm || !bridge) return;
    JNIEnv* e=nullptr; bool attach=vm->GetEnv((void**)&e,JNI_VERSION_1_8)!=JNI_OK;
    if (attach && vm->AttachCurrentThread((void**)&e,nullptr)!=JNI_OK) return;
    e->PushLocalFrame(12);
    jbyteArray bytes=nullptr;
    if (value) { bytes=e->NewByteArray((jsize)value.length);
        e->SetByteArrayRegion(bytes,0,(jsize)value.length,(const jbyte*)value.bytes); }
    e->CallStaticVoidMethod(bridge,eventMethod,id,(jint)kind,JString(e,key),JString(e,detail),bytes,(jint)status);
    if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); }
    e->PopLocalFrame(nullptr);
    if (attach) vm->DetachCurrentThread();
}
void IOError(JNIEnv* e, const char* message) { e->ThrowNew(e->FindClass("java/io/IOException"),message); }
IOBluetoothDevice* Classic(NSString* address) {
    return [IOBluetoothDevice deviceWithAddressString:[address stringByReplacingOccurrencesOfString:@":" withString:@"-"]];
}
NSString* Address(IOBluetoothDevice* d) {
    return [[d.addressString stringByReplacingOccurrencesOfString:@"-" withString:@":"] uppercaseString];
}
IOBluetoothSDPUUID* SDP(NSString* text) {
    NSUUID* u=[[NSUUID alloc] initWithUUIDString:text]; if (!u) return nil;
    uuid_t bytes; [u getUUIDBytes:bytes]; return [IOBluetoothSDPUUID uuidWithBytes:bytes length:16];
}
NSArray<NSString*>* UUIDs(IOBluetoothDevice* d) {
    NSMutableOrderedSet* out=[NSMutableOrderedSet orderedSet];
    if (getenv("MACAPK_TRACE_BLUETOOTH")) NSLog(@"[bluetooth] services for %@: %lu",d.name,(unsigned long)d.services.count);
    for (IOBluetoothSDPServiceRecord* r in d.services) {
        if (getenv("MACAPK_TRACE_BLUETOOTH")) NSLog(@"[bluetooth] service classes: %@",[r getAttributeDataElement:0x0001]);
        IOBluetoothSDPDataElement* classes=[r getAttributeDataElement:0x0001];
        // macOS also represents a one-element service-class list as a UUID
        // element directly. Both shapes occur in the XM4's real SDP records.
        NSArray* elements=[classes getArrayValue] ?: (classes ? @[classes] : @[]);
        for (IOBluetoothSDPDataElement* el in elements) {
            NSData* bytes=[[el getUUIDValue] getUUIDWithLength:16];
            if (bytes.length==16) [out addObject:[[NSUUID alloc] initWithUUIDBytes:(const unsigned char*)bytes.bytes].UUIDString];
        }
    }
    return out.array;
}
struct SocketState {
    std::mutex mu; std::condition_variable cv;
    std::deque<uint8_t> incoming;
    bool connected=false, completed=false, closed=false;
    int error=0, mtu=0;
};
std::mutex socketsMu;
std::unordered_map<jlong,std::shared_ptr<SocketState>> sockets;
std::atomic<jlong> nextSocket{1};
std::shared_ptr<SocketState> Socket(jlong id) {
    std::lock_guard<std::mutex> lock(socketsMu);
    auto it=sockets.find(id); return it==sockets.end()?nullptr:it->second;
}
}

@interface MacApkBTSocket : NSObject <IOBluetoothRFCOMMChannelDelegate> {
@public std::shared_ptr<SocketState> state;
}
@property IOBluetoothDevice* device;
@property IOBluetoothSDPUUID* uuid;
@property IOBluetoothRFCOMMChannel* channel;
@property BOOL secure;
@end
@implementation MacApkBTSocket
- (void)fail:(IOReturn)status {
    std::lock_guard<std::mutex> lock(state->mu);
    state->error=status; state->completed=true; state->connected=false; state->cv.notify_all();
}
- (void)sdpQueryComplete:(IOBluetoothDevice*)device status:(IOReturn)status {
    { std::lock_guard<std::mutex> lock(state->mu); if (state->closed) return; }
    if (getenv("MACAPK_TRACE_BLUETOOTH")) fprintf(stderr,"[bluetooth] SDP completed status=0x%x\n",status);
    if (status!=kIOReturnSuccess) { [self fail:status]; return; }
    BluetoothRFCOMMChannelID channelID=0;
    IOBluetoothSDPServiceRecord* service=[device getServiceRecordForUUID:self.uuid];
    if (!service || [service getRFCOMMChannelID:&channelID]!=kIOReturnSuccess) {
        [self fail:kIOReturnNotFound]; return;
    }
    if (self.secure && [device requestAuthentication]!=kIOReturnSuccess) {
        [self fail:kIOReturnNotPermitted]; return;
    }
    IOBluetoothRFCOMMChannel* channel=nil;
    IOReturn r=[device openRFCOMMChannelAsync:&channel withChannelID:channelID delegate:self];
    self.channel=channel;
    if (r!=kIOReturnSuccess) [self fail:r];
}
- (void)rfcommChannelOpenComplete:(IOBluetoothRFCOMMChannel*)channel status:(IOReturn)status {
    if (getenv("MACAPK_TRACE_BLUETOOTH")) fprintf(stderr,"[bluetooth] RFCOMM open status=0x%x mtu=%u\n",status,[channel getMTU]);
    bool closed;
    { std::lock_guard<std::mutex> lock(state->mu);
      closed=state->closed; state->error=status; state->completed=true;
      state->connected=!closed && status==kIOReturnSuccess; state->mtu=[channel getMTU]; state->cv.notify_all(); }
    if (closed) [channel closeChannel];
}
- (void)rfcommChannelData:(IOBluetoothRFCOMMChannel*)channel data:(void*)data length:(size_t)length {
    if (getenv("MACAPK_TRACE_BLUETOOTH")) fprintf(stderr,"[bluetooth] RFCOMM received %zu bytes\n",length);
    bool overflow=false;
    { std::lock_guard<std::mutex> lock(state->mu);
      if (state->closed) return;
      if (state->incoming.size()+length>4*1024*1024) { state->error=kIOReturnNoSpace; state->connected=false; overflow=true; }
      else { auto p=(uint8_t*)data; state->incoming.insert(state->incoming.end(),p,p+length); }
      state->cv.notify_all(); }
    if (overflow) [channel closeChannel];
}
- (void)rfcommChannelClosed:(IOBluetoothRFCOMMChannel*)channel {
    std::lock_guard<std::mutex> lock(state->mu);
    state->connected=false; state->completed=true; state->cv.notify_all();
}
@end

@interface MacApkBTDiscovery : NSObject <IOBluetoothDeviceInquiryDelegate>
@property IOBluetoothDeviceInquiry* inquiry;
@property long long listener;
@property(copy) void (^completion)(void);
@end
@implementation MacApkBTDiscovery
- (void)deviceInquiryDeviceFound:(IOBluetoothDeviceInquiry*)sender device:(IOBluetoothDevice*)device {
    Event(self.listener,1,Address(device),device.name,nil,(int)device.RSSI);
}
- (void)deviceInquiryComplete:(IOBluetoothDeviceInquiry*)sender error:(IOReturn)error aborted:(BOOL)aborted {
    Event(self.listener,2,nil,nil,nil,error);
    if (self.completion) self.completion();
}
- (void)sdpQueryComplete:(IOBluetoothDevice*)device status:(IOReturn)status {
    Event(self.listener,3,Address(device),[UUIDs(device) componentsJoinedByString:@","],nil,status);
    if (self.completion) self.completion();
}
@end

@interface MacApkBTGatt : NSObject <CBPeripheralDelegate>
@property CBPeripheral* peripheral;
@property long long listener;
@property NSMutableDictionary<NSString*,id>* attributes;
@property NSInteger pending;
@end
@interface MacApkBTCentral : NSObject <CBCentralManagerDelegate>
@property CBCentralManager* manager;
@property NSMutableDictionary<NSString*,CBPeripheral*>* peripherals;
@property NSMutableDictionary<NSString*,NSString*>* identifiers;
@property NSMutableSet<NSNumber*>* scans;
@property NSMutableDictionary<NSNumber*,MacApkBTGatt*>* clients;
@end
static MacApkBTCentral* central;
static NSMutableDictionary<NSNumber*,MacApkBTSocket*>* delegates;
static NSMutableDictionary<NSNumber*,MacApkBTDiscovery*>* inquiries;
static NSMutableDictionary<NSNumber*,MacApkBTDiscovery*>* sdpQueries;
static NSMutableDictionary<NSString*,NSNumber*>* connectionStates;
static NSString* BLEAddress(CBPeripheral* p) {
    // CoreBluetooth hides MAC addresses. Use a persistent, local handle and
    // map it back to the host identifier; never use it for Classic connections.
    for (NSString* address in central.identifiers)
        if ([central.identifiers[address] isEqual:p.identifier.UUIDString]) return address;
    uuid_t bytes; [p.identifier getUUIDBytes:bytes];
    NSString* address=nil;
    for (unsigned salt=0;salt<256;salt++) {
        address=[NSString stringWithFormat:@"02:%02X:%02X:%02X:%02X:%02X",bytes[11],bytes[12],bytes[13],bytes[14],bytes[15]^salt];
        if (!central.identifiers[address]) break;
    }
    central.identifiers[address]=p.identifier.UUIDString;
    [[NSUserDefaults standardUserDefaults] setObject:central.identifiers forKey:@"MacApkBLEIdentifiers"];
    return address;
}
static void Ensure() {
    if (central) return;
    delegates=[NSMutableDictionary dictionary]; inquiries=[NSMutableDictionary dictionary]; sdpQueries=[NSMutableDictionary dictionary];
    central=[MacApkBTCentral new]; central.peripherals=[NSMutableDictionary dictionary];
    central.clients=[NSMutableDictionary dictionary]; central.scans=[NSMutableSet set];
    central.identifiers=[[[NSUserDefaults standardUserDefaults] dictionaryForKey:@"MacApkBLEIdentifiers"] mutableCopy] ?: [NSMutableDictionary dictionary];
    central.manager=[[CBCentralManager alloc] initWithDelegate:central queue:bluetoothCallbacks
        options:@{CBCentralManagerOptionShowPowerAlertKey:@NO}];
    connectionStates=[NSMutableDictionary dictionary];
    [NSTimer scheduledTimerWithTimeInterval:1 repeats:YES block:^(NSTimer*) {
        for (IOBluetoothDevice* d in [IOBluetoothDevice pairedDevices]) {
            NSString* address=Address(d);
            for (int profile : {0,1,2}) {
                int service=profile==2?0x110b:profile==1?0x111e:0;
                BOOL connected=d.isConnected && (!service || [d getServiceRecordForUUID:[IOBluetoothSDPUUID uuid16:service]]);
                NSString* key=[address stringByAppendingFormat:@"/%d",profile];
                NSNumber* previous=connectionStates[key]; connectionStates[key]=@(connected);
                if (previous && previous.boolValue!=connected)
                    Event(0,6,address,[NSString stringWithFormat:@"%d",profile],nil,connected?2:0);
            }
        }
    }];
}
static CBPeripheral* Peripheral(NSString* address) {
    NSString* identifier=central.identifiers[address]; if (!identifier) return nil;
    CBPeripheral* p=central.peripherals[identifier];
    if (!p) { NSUUID* uuid=[[NSUUID alloc] initWithUUIDString:identifier];
        p=[central.manager retrievePeripheralsWithIdentifiers:@[uuid]].firstObject;
        if (p) central.peripherals[identifier]=p; }
    return p;
}
@implementation MacApkBTCentral
- (void)centralManagerDidUpdateState:(CBCentralManager*)manager { Main(^{
    int status=manager.state==CBManagerStatePoweredOn?12:10;
    Event(0,0,nil,nil,nil,status);
    if (manager.state==CBManagerStatePoweredOn && self.scans.count)
        [manager scanForPeripheralsWithServices:nil options:@{CBCentralManagerScanOptionAllowDuplicatesKey:@YES}];
    else if (manager.state==CBManagerStateUnauthorized || manager.state==CBManagerStateUnsupported)
        for (NSNumber* id in self.scans.allObjects) Event(id.longLongValue,4,nil,nil,nil,3);
}); }
- (void)centralManager:(CBCentralManager*)manager didDiscoverPeripheral:(CBPeripheral*)p
        advertisementData:(NSDictionary*)ad RSSI:(NSNumber*)rssi { Main(^{
    self.peripherals[p.identifier.UUIDString]=p;
    NSString* address=BLEAddress(p);
    // Reconstruct AD fields from CoreBluetooth's parsed, real advertisement.
    NSMutableData* record=[NSMutableData data];
    void (^field)(uint8_t,NSData*)=^(uint8_t type,NSData* value) {
        if (!value || value.length>254) return;
        uint8_t header[2]={(uint8_t)(value.length+1),type};
        [record appendBytes:header length:2]; [record appendData:value];
    };
    field(9,[ad[CBAdvertisementDataLocalNameKey] dataUsingEncoding:NSUTF8StringEncoding]);
    field(0xff,ad[CBAdvertisementDataManufacturerDataKey]);
    for (CBUUID* uuid in ad[CBAdvertisementDataServiceUUIDsKey]) {
        NSMutableData* reversed=[NSMutableData dataWithLength:uuid.data.length];
        for (NSUInteger i=0;i<uuid.data.length;i++) ((uint8_t*)reversed.mutableBytes)[i]=((const uint8_t*)uuid.data.bytes)[uuid.data.length-i-1];
        field(uuid.data.length==2?3:7,reversed);
    }
    NSDictionary* serviceData=ad[CBAdvertisementDataServiceDataKey];
    for (CBUUID* uuid in serviceData) {
        NSMutableData* payload=[NSMutableData dataWithLength:uuid.data.length];
        for (NSUInteger i=0;i<uuid.data.length;i++) ((uint8_t*)payload.mutableBytes)[i]=((const uint8_t*)uuid.data.bytes)[uuid.data.length-i-1];
        [payload appendData:serviceData[uuid]];
        field(uuid.data.length==2?0x16:uuid.data.length==4?0x20:0x21,payload);
    }
    for (NSNumber* id in self.scans.allObjects)
        Event(id.longLongValue,5,address,ad[CBAdvertisementDataLocalNameKey] ?: p.name,record,rssi.intValue);
}); }
- (void)centralManager:(CBCentralManager*)manager didConnectPeripheral:(CBPeripheral*)p { Main(^{
    for (MacApkBTGatt* g in self.clients.allValues) if (g.peripheral==p) { p.delegate=g; Event(g.listener,10,nil,nil,nil,2); }
}); }
- (void)centralManager:(CBCentralManager*)manager didFailToConnectPeripheral:(CBPeripheral*)p error:(NSError*)error { Main(^{
    for (MacApkBTGatt* g in self.clients.allValues) if (g.peripheral==p) Event(g.listener,10,nil,nil,nil,0x101);
}); }
- (void)centralManager:(CBCentralManager*)manager didDisconnectPeripheral:(CBPeripheral*)p error:(NSError*)error { Main(^{
    for (MacApkBTGatt* g in self.clients.allValues) if (g.peripheral==p) Event(g.listener,10,nil,nil,nil,error?0x101:0);
}); }
@end
@implementation MacApkBTGatt
- (NSString*)key:(CBCharacteristic*)c { return [NSString stringWithFormat:@"%@/%@",c.service.UUID.UUIDString,c.UUID.UUIDString]; }
- (void)finished {
    if (--self.pending==0) Event(self.listener,14);
}
- (void)peripheral:(CBPeripheral*)p didDiscoverServices:(NSError*)error { Main(^{
    if (error) { Event(self.listener,14,nil,nil,nil,0x101); return; }
    self.pending=1;
    for (CBService* s in p.services) {
        self.attributes[s.UUID.UUIDString]=s;
        Event(self.listener,11,s.UUID.UUIDString,nil,nil,s.isPrimary?0:1);
        self.pending++; [p discoverCharacteristics:nil forService:s];
    }
    [self finished];
}); }
- (void)peripheral:(CBPeripheral*)p didDiscoverCharacteristicsForService:(CBService*)s error:(NSError*)error { Main(^{
    if (error) { Event(self.listener,14,nil,nil,nil,0x101); return; }
    for (CBCharacteristic* c in s.characteristics) {
        NSString* key=[self key:c]; self.attributes[key]=c;
        Event(self.listener,12,key,nil,nil,(int)c.properties);
        self.pending++; [p discoverDescriptorsForCharacteristic:c];
    }
    [self finished];
}); }
- (void)peripheral:(CBPeripheral*)p didDiscoverDescriptorsForCharacteristic:(CBCharacteristic*)c error:(NSError*)error { Main(^{
    if (error) { Event(self.listener,14,nil,nil,nil,0x101); return; }
    for (CBDescriptor* d in c.descriptors) {
        NSString* key=[[self key:c] stringByAppendingFormat:@"/%@",d.UUID.UUIDString]; self.attributes[key]=d;
        Event(self.listener,13,key);
    }
    [self finished];
}); }
- (void)peripheral:(CBPeripheral*)p didUpdateValueForCharacteristic:(CBCharacteristic*)c error:(NSError*)error { Main(^{
    Event(self.listener,15,[self key:c],nil,c.value,error?0x101:0);
}); }
- (void)peripheral:(CBPeripheral*)p didWriteValueForCharacteristic:(CBCharacteristic*)c error:(NSError*)error { Main(^{
    Event(self.listener,16,[self key:c],nil,nil,error?0x101:0);
}); }
- (void)peripheral:(CBPeripheral*)p didUpdateValueForDescriptor:(CBDescriptor*)d error:(NSError*)error { Main(^{
    NSData* data=[d.value isKindOfClass:NSData.class]?d.value:nil;
    if ([d.value isKindOfClass:NSNumber.class]) { uint16_t value=[d.value unsignedShortValue]; data=[NSData dataWithBytes:&value length:2]; }
    Event(self.listener,17,[[self key:d.characteristic] stringByAppendingFormat:@"/%@",d.UUID.UUIDString],nil,data,error?0x101:0);
}); }
- (void)peripheral:(CBPeripheral*)p didWriteValueForDescriptor:(CBDescriptor*)d error:(NSError*)error { Main(^{
    Event(self.listener,18,[[self key:d.characteristic] stringByAppendingFormat:@"/%@",d.UUID.UUIDString],nil,nil,error?0x101:0);
}); }
- (void)peripheral:(CBPeripheral*)p didUpdateNotificationStateForCharacteristic:(CBCharacteristic*)c error:(NSError*)error { Main(^{
    // CoreBluetooth owns the CCCD. A pending Android CCCD write completes here.
    Event(self.listener,19,[self key:c],nil,nil,error?0x101:0);
}); }
- (void)peripheral:(CBPeripheral*)p didReadRSSI:(NSNumber*)rssi error:(NSError*)error { Main(^{
    Event(self.listener,20,nil,rssi.stringValue,nil,error?0x101:0);
}); }
@end

namespace macapk::bluetooth {
namespace {
jint State(JNIEnv*,jclass) {
    __block int state=10;
    Main(^{ Ensure();
        if (CBManager.authorization==CBManagerAuthorizationDenied || CBManager.authorization==CBManagerAuthorizationRestricted) state=-2;
        else if (central.manager.state==CBManagerStateUnsupported) state=-3;
        else state=([IOBluetoothHostController defaultController].powerState==kBluetoothHCIPowerStateON)?12:10;
    }); return state;
}
jobjectArray Devices(JNIEnv* e,jclass,jint profile,jboolean connected) {
    __block NSMutableArray* result=[NSMutableArray array];
    Main(^{ Ensure();
        for (IOBluetoothDevice* d in [IOBluetoothDevice pairedDevices]) {
            if (connected && !d.isConnected) continue;
            // Profiles require the corresponding advertised SDP service, not
            // merely an ACL connection (a mouse is not an A2DP headset).
            int service=profile==2?0x110b:profile==1?0x111e:0;
            if (service && ![d getServiceRecordForUUID:[IOBluetoothSDPUUID uuid16:service]]) continue;
            if (profile==7) continue;
            [result addObject:Address(d)];
        }
        if (profile==7) for (MacApkBTGatt* g in central.clients.allValues)
            if (!connected || g.peripheral.state==CBPeripheralStateConnected) [result addObject:BLEAddress(g.peripheral)];
    }); return Strings(e,result);
}
jstring Name(JNIEnv* e,jclass,jstring address) {
    NSString* a=String(e,address); __block NSString* name;
    Main(^{ Ensure(); CBPeripheral* p=Peripheral(a); name=p?p.name:Classic(a).name; }); return JString(e,name);
}
jint Info(JNIEnv* e,jclass,jstring address,jint field) {
    NSString* a=String(e,address); __block int value=0;
    Main(^{ Ensure(); CBPeripheral* p=Peripheral(a); IOBluetoothDevice* d=p?nil:Classic(a);
        if (field==0) value=d.isPaired?12:10;
        if (field==1) value=p?2:(d?1:0);
        if (field==2) value=(int)d.classOfDevice;
        if (field==3) value=p?p.state==CBPeripheralStateConnected:d.isConnected;
    }); return value;
}
jobjectArray Uuids(JNIEnv* e,jclass,jstring address) {
    NSString* a=String(e,address); __block NSArray* result;
    Main(^{ Ensure(); result=UUIDs(Classic(a)); }); return Strings(e,result);
}
jboolean Discover(JNIEnv*,jclass,jlong listener,jboolean start) {
    __block BOOL ok=NO;
    Main(^{ Ensure(); NSNumber* key=@(listener);
        if (!start) { MacApkBTDiscovery* old=inquiries[key]; ok=[old.inquiry stop]==kIOReturnSuccess; [inquiries removeObjectForKey:key]; return; }
        MacApkBTDiscovery* d=[MacApkBTDiscovery new]; d.listener=listener;
        d.completion=^{ Main(^{ [inquiries removeObjectForKey:key]; }); };
        d.inquiry=[IOBluetoothDeviceInquiry inquiryWithDelegate:d]; d.inquiry.updateNewDeviceNames=YES;
        inquiries[key]=d; ok=[d.inquiry start]==kIOReturnSuccess;
        if (!ok) [inquiries removeObjectForKey:key];
    }); return ok;
}
jboolean Fetch(JNIEnv* e,jclass,jstring address,jlong listener) {
    NSString* a=String(e,address); __block BOOL ok=NO;
    Main(^{ Ensure(); MacApkBTDiscovery* d=[MacApkBTDiscovery new]; d.listener=listener;
        NSNumber* key=@(listener); sdpQueries[key]=d;
        d.completion=^{ Main(^{ [sdpQueries removeObjectForKey:key]; }); };
        ok=[Classic(a) performSDPQuery:d]==kIOReturnSuccess;
        if (!ok) [sdpQueries removeObjectForKey:key];
    }); return ok;
}
jlong Create(JNIEnv* e,jclass,jstring address,jstring uuid,jboolean secure) {
    NSString* a=String(e,address), *u=String(e,uuid);
    jlong id=nextSocket.fetch_add(1); auto state=std::make_shared<SocketState>();
    { std::lock_guard<std::mutex> lock(socketsMu); sockets[id]=state; }
    Main(^{ Ensure(); MacApkBTSocket* d=[MacApkBTSocket new]; d->state=state;
        d.device=Classic(a); d.uuid=SDP(u); d.secure=secure; delegates[@(id)]=d; });
    return id;
}
void Close(JNIEnv*,jclass,jlong id) {
    auto state=Socket(id); if (!state) return;
    { std::lock_guard<std::mutex> lock(state->mu); state->closed=true; state->connected=false; state->cv.notify_all(); }
    Main(^{ MacApkBTSocket* d=delegates[@(id)]; [d.channel setDelegate:nil]; [d.channel closeChannel]; [delegates removeObjectForKey:@(id)]; });
    std::lock_guard<std::mutex> lock(socketsMu); sockets.erase(id);
}
void Connect(JNIEnv* e,jclass cls,jlong id) {
    auto state=Socket(id); if (!state) { IOError(e,"Bluetooth socket is closed"); return; }
    if ([NSThread isMainThread]) { IOError(e,"Blocking Bluetooth connect on the host UI thread"); return; }
    Main(^{ MacApkBTSocket* d=delegates[@(id)];
        if (!d || !d.uuid || !d.device) { std::lock_guard<std::mutex> lock(state->mu); state->error=kIOReturnBadArgument; state->completed=true; state->cv.notify_all(); return; }
        IOReturn result=[d.device performSDPQuery:d]; if (result!=kIOReturnSuccess) [d fail:result];
    });
    std::unique_lock<std::mutex> lock(state->mu);
    bool done=state->cv.wait_for(lock,std::chrono::seconds(25),[&]{return state->completed||state->closed;});
    if (!done || !state->connected) {
        char message[128]; snprintf(message,sizeof message,"macOS RFCOMM connection failed (%s, status=0x%x)",done?"closed or rejected":"timeout",state->error);
        lock.unlock(); Close(e,cls,id); IOError(e,message);
    }
}
jint Read(JNIEnv* e,jclass,jlong id,jbyteArray bytes,jint offset,jint count) {
    auto state=Socket(id); if (!state) { IOError(e,"Bluetooth socket is closed"); return -1; }
    if (!bytes || offset<0 || count<0 || offset>e->GetArrayLength(bytes)-count) { e->ThrowNew(e->FindClass("java/lang/IndexOutOfBoundsException"),"Bluetooth read range"); return -1; }
    if (!count) return 0;
    std::unique_lock<std::mutex> lock(state->mu);
    if (!state->connected && !state->completed) { IOError(e,"Bluetooth socket is not connected"); return -1; }
    state->cv.wait(lock,[&]{return !state->incoming.empty()||!state->connected||state->closed;});
    if (state->closed || state->error) { IOError(e,"Bluetooth socket was closed or failed"); return -1; }
    if (state->incoming.empty()) return -1;
    int n=std::min((size_t)count,state->incoming.size()); std::vector<jbyte> copy(n);
    for(int i=0;i<n;i++) { copy[i]=state->incoming.front(); state->incoming.pop_front(); }
    lock.unlock(); e->SetByteArrayRegion(bytes,offset,n,copy.data()); return n;
}
void Write(JNIEnv* e,jclass,jlong id,jbyteArray bytes,jint offset,jint count) {
    if (!bytes || offset<0 || count<0 || offset>e->GetArrayLength(bytes)-count) { e->ThrowNew(e->FindClass("java/lang/IndexOutOfBoundsException"),"Bluetooth write range"); return; }
    auto state=Socket(id); if (!state) { IOError(e,"Bluetooth socket is closed"); return; }
    { std::lock_guard<std::mutex> lock(state->mu); if (!state->connected) { IOError(e,"Bluetooth socket is not connected"); return; } }
    std::vector<uint8_t> copy(count); e->GetByteArrayRegion(bytes,offset,count,(jbyte*)copy.data());
    __block IOReturn error=kIOReturnSuccess;
    Main(^{ MacApkBTSocket* d=delegates[@(id)]; if (!d.channel) { error=kIOReturnNotOpen; return; }
        size_t mtu=[d.channel getMTU]; if (!mtu) { error=kIOReturnNotReady; return; }
        for(size_t at=0;at<copy.size() && error==kIOReturnSuccess;at+=mtu)
            error=[d.channel writeSync:(void*)(copy.data()+at) length:(UInt16)std::min(mtu,copy.size()-at)];
    });
    if (error!=kIOReturnSuccess) IOError(e,"macOS RFCOMM write failed");
    if (getenv("MACAPK_TRACE_BLUETOOTH")) fprintf(stderr,"[bluetooth] RFCOMM wrote %d bytes status=0x%x\n",count,error);
}
jint SocketInfo(JNIEnv*,jclass,jlong id,jint field) {
    auto state=Socket(id); if (!state) return 0;
    std::lock_guard<std::mutex> lock(state->mu); return field==0?state->connected:field==1?state->mtu:(int)state->incoming.size();
}
jboolean Scan(JNIEnv*,jclass,jlong id,jboolean start) {
    __block BOOL ok=YES;
    Main(^{ Ensure();
        if (!start) { [central.scans removeObject:@(id)]; if(!central.scans.count) [central.manager stopScan]; return; }
        if (central.manager.state==CBManagerStateUnauthorized || central.manager.state==CBManagerStateUnsupported || central.manager.state==CBManagerStatePoweredOff) { ok=NO; return; }
        [central.scans addObject:@(id)];
        if (central.manager.state==CBManagerStatePoweredOn) [central.manager scanForPeripheralsWithServices:nil options:@{CBCentralManagerScanOptionAllowDuplicatesKey:@YES}];
    }); return ok;
}
jboolean GattConnect(JNIEnv* e,jclass,jlong id,jstring address) {
    NSString* a=String(e,address); __block BOOL ok=NO;
    Main(^{ Ensure(); CBPeripheral* p=Peripheral(a); if (!p) return;
        for(MacApkBTGatt* existing in central.clients.allValues) if (existing.peripheral==p && existing.listener!=id) return;
        MacApkBTGatt* g=[MacApkBTGatt new]; g.listener=id; g.peripheral=p; g.attributes=[NSMutableDictionary dictionary];
        central.clients[@(id)]=g; p.delegate=g; ok=YES;
        if (p.state==CBPeripheralStateConnected) dispatch_async(bluetoothCallbacks,^{ Event(id,10,nil,nil,nil,2); });
        else [central.manager connectPeripheral:p options:nil];
    }); return ok;
}
void GattClose(JNIEnv*,jclass,jlong id) {
    Main(^{ MacApkBTGatt* g=central.clients[@(id)]; if (!g) return;
        [central.manager cancelPeripheralConnection:g.peripheral]; g.peripheral.delegate=nil; [central.clients removeObjectForKey:@(id)]; });
}
jboolean Operation(JNIEnv* e,jclass,jlong id,jint op,jstring key,jbyteArray bytes,jint arg) {
    NSString* k=String(e,key); NSData* data=nil;
    if(bytes) { jsize n=e->GetArrayLength(bytes); NSMutableData* b=[NSMutableData dataWithLength:n]; e->GetByteArrayRegion(bytes,0,n,(jbyte*)b.mutableBytes); data=b; }
    __block BOOL ok=NO;
    Main(^{ MacApkBTGatt* g=central.clients[@(id)]; if(!g) return;
        CBPeripheral* p=g.peripheral; if(op==9) { [central.manager cancelPeripheralConnection:p]; ok=YES; return; }
        if(p.state!=CBPeripheralStateConnected) return;
        NSObject* attribute=g.attributes[k]; ok=YES;
        switch(op) {
        case 1: [g.attributes removeAllObjects]; [p discoverServices:nil]; break;
        case 2: if([attribute isKindOfClass:CBCharacteristic.class]) [p readValueForCharacteristic:(CBCharacteristic*)attribute]; else ok=NO; break;
        case 3: if([attribute isKindOfClass:CBCharacteristic.class] && data) {
            CBCharacteristicWriteType type=arg==1?CBCharacteristicWriteWithoutResponse:CBCharacteristicWriteWithResponse;
            if(data.length>[p maximumWriteValueLengthForType:type] || (type==CBCharacteristicWriteWithoutResponse && !p.canSendWriteWithoutResponse)) { ok=NO; break; }
            [p writeValue:data forCharacteristic:(CBCharacteristic*)attribute type:type];
            if(type==CBCharacteristicWriteWithoutResponse) dispatch_async(bluetoothCallbacks,^{ Event(id,16,k); });
        } else ok=NO; break;
        case 4: if([attribute isKindOfClass:CBDescriptor.class]) [p readValueForDescriptor:(CBDescriptor*)attribute]; else ok=NO; break;
        case 5: if([attribute isKindOfClass:CBDescriptor.class] && data) {
            CBDescriptor* d=(CBDescriptor*)attribute;
            if([d.UUID isEqual:[CBUUID UUIDWithString:@"2902"]] && data.length==2) {
                const uint8_t* v=(const uint8_t*)data.bytes; [p setNotifyValue:(v[0]&3)!=0 forCharacteristic:d.characteristic];
            } else [p writeValue:data forDescriptor:d];
        } else ok=NO; break;
        case 6: if([attribute isKindOfClass:CBCharacteristic.class]) { /* Android local subscription; CCCD write enables the host notify. */ } else ok=NO; break;
        case 7: [p readRSSI]; break;
        default: ok=NO;
        }
    }); return ok;
}
#define METHOD(name,sig,fn) {const_cast<char*>(name),const_cast<char*>(sig),reinterpret_cast<void*>(fn)}
JNINativeMethod methods[]={
    METHOD("nativeState","()I",State), METHOD("devices","(IZ)[Ljava/lang/String;",Devices),
    METHOD("name","(Ljava/lang/String;)Ljava/lang/String;",Name), METHOD("info","(Ljava/lang/String;I)I",Info),
    METHOD("uuids","(Ljava/lang/String;)[Ljava/lang/String;",Uuids), METHOD("discover","(JZ)Z",Discover),
    METHOD("fetchUuids","(Ljava/lang/String;J)Z",Fetch), METHOD("socketCreate","(Ljava/lang/String;Ljava/lang/String;Z)J",Create),
    METHOD("socketConnect","(J)V",Connect), METHOD("socketRead","(J[BII)I",Read),
    METHOD("socketWrite","(J[BII)V",Write), METHOD("socketInfo","(JI)I",SocketInfo), METHOD("socketClose","(J)V",Close),
    METHOD("scan","(JZ)Z",Scan), METHOD("gattConnect","(JLjava/lang/String;)Z",GattConnect),
    METHOD("gattClose","(J)V",GattClose), METHOD("gattOperation","(JILjava/lang/String;[BI)Z",Operation)
};
}
void RegisterBluetoothBridgeMethods(JNIEnv* e) {
    jclass c=e->FindClass("com/macapk/loader/NativeBluetooth");
    if (!c) { e->ExceptionClear(); return; }
    if(e->RegisterNatives(c,methods,sizeof methods/sizeof methods[0])!=JNI_OK) { e->ExceptionDescribe(); e->ExceptionClear(); return; }
    e->GetJavaVM(&vm); bridge=(jclass)e->NewGlobalRef(c);
    eventMethod=e->GetStaticMethodID(c,"onNativeEvent","(JILjava/lang/String;Ljava/lang/String;[BI)V");
    e->DeleteLocalRef(c);
}
}
