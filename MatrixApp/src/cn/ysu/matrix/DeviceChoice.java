package cn.ysu.matrix;

/** Keep the connection target and its visible identity together while sorting. */
final class DeviceChoice<T> implements Comparable<DeviceChoice<T>> {
    final T target;
    final String name,address;
    final boolean previous;
    final boolean bleOnly;
    private final int order;

    DeviceChoice(T target,String rawName,String alias,String address,boolean bleOnly,String last){
        this.target=target;
        this.address=address;
        this.bleOnly=bleOnly;
        previous=address.equals(last);
        String original=clean(rawName), local=clean(alias);
        name=!local.isEmpty()?local:!original.isEmpty()?original:"未命名设备";
        boolean preferred=Protocol.DEVICE.equalsIgnoreCase(original)||Protocol.DEVICE.equalsIgnoreCase(local);
        order=previous?0:preferred?1:2;
    }
    private static String clean(String text){
        return text==null?"":text.replace('\n',' ').replace('\r',' ').trim();
    }
    String subtitle(){
        return address+(bleOnly?"  ·  BLE":"  ·  SPP")+(previous?"  ·  上次连接":"");
    }
    @Override public int compareTo(DeviceChoice<T> other){
        int c=Integer.compare(order,other.order);
        if(c==0)c=name.compareToIgnoreCase(other.name);
        return c==0?address.compareTo(other.address):c;
    }
}
