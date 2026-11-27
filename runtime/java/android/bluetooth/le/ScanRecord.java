package android.bluetooth.le;

import android.os.ParcelUuid;
import android.util.SparseArray;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Parsed advertising fields returned by the host scanner. */
public final class ScanRecord {
    private byte[] bytes;
    private String name;
    private int flags=-1, power=Integer.MIN_VALUE;
    private final List<ParcelUuid> services=new ArrayList<>(), solicitation=new ArrayList<>();
    private final Map<ParcelUuid,byte[]> serviceData=new HashMap<>();
    private final SparseArray<byte[]> manufacturer=new SparseArray<>();
    ScanRecord() {}
    public static ScanRecord parseFromBytes(byte[] bytes) {
        if(bytes==null) return null;
        ScanRecord r=new ScanRecord(); r.bytes=bytes.clone();
        for(int at=0;at<bytes.length;) {
            int length=bytes[at++]&255; if(length==0) break;
            if(at+length>bytes.length) break;
            int type=bytes[at++]&255, n=length-1;
            byte[] data=Arrays.copyOfRange(bytes,at,at+n);
            if(type==1 && n>0) r.flags=data[0]&255;
            else if(type==8 || type==9) r.name=new String(data,StandardCharsets.UTF_8);
            else if(type==10 && n>0) r.power=data[0];
            else if(type==0xff && n>=2) r.manufacturer.put((data[0]&255)|((data[1]&255)<<8),Arrays.copyOfRange(data,2,n));
            else if(type==2 || type==3 || type==4 || type==5 || type==6 || type==7 || type==0x14 || type==0x15 || type==0x1f) {
                int size=(type==2||type==3||type==0x14)?2:(type==4||type==5||type==0x1f)?4:16;
                List<ParcelUuid> target=(type==0x14||type==0x15||type==0x1f)?r.solicitation:r.services;
                for(int i=0;i+size<=n;i+=size) target.add(uuid(data,i,size));
            } else if(type==0x16 || type==0x20 || type==0x21) {
                int size=type==0x16?2:type==0x20?4:16;
                if(n>=size) r.serviceData.put(uuid(data,0,size),Arrays.copyOfRange(data,size,n));
            }
            at+=n;
        }
        return r;
    }
    private static ParcelUuid uuid(byte[] data,int at,int size) {
        if(size==16) { java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(data,at,16).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            long low=b.getLong(), high=b.getLong(); return new ParcelUuid(new UUID(high,low)); }
        long value=0; for(int i=0;i<size;i++) value|=(long)(data[at+i]&255)<<(8*i);
        return new ParcelUuid(UUID.fromString(String.format(java.util.Locale.ROOT,"%08x-0000-1000-8000-00805f9b34fb",value)));
    }
    public int getAdvertiseFlags(){return flags;}
    public List<ParcelUuid> getServiceUuids(){return services.isEmpty()?null:Collections.unmodifiableList(services);}
    public Map<ParcelUuid,byte[]> getServiceData(){return Collections.unmodifiableMap(serviceData);}
    public byte[] getServiceData(ParcelUuid uuid){return serviceData.get(uuid);}
    public SparseArray<byte[]> getManufacturerSpecificData(){return manufacturer;}
    public byte[] getManufacturerSpecificData(int id){return manufacturer.get(id);}
    public List<ParcelUuid> getServiceSolicitationUuids(){return Collections.unmodifiableList(solicitation);}
    public String getDeviceName(){return name;}
    public int getTxPowerLevel(){return power;}
    public byte[] getBytes(){return bytes==null?null:bytes.clone();}
    @Override public String toString(){return "ScanRecord[name="+name+", services="+services+"]";}
}
