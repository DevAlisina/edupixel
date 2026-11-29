import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class MulticastProbe {
    static PrintStream report;
    static void log(String line) { System.out.println(line); report.println(line); report.flush(); }
    static boolean step(String name, Action action) {
        try { action.run(); log("  " + name + ": OK"); return true; }
        catch (Exception e) { log("  " + name + ": FAIL " + e);
            e.printStackTrace(report); return false; }
    }
    interface Action { void run() throws Exception; }
    static byte[] query() throws IOException {
        byte[] label=("edupixel-probe-"+UUID.randomUUID()).getBytes(StandardCharsets.US_ASCII);
        var bytes=new ByteArrayOutputStream();
        byte[] header=new byte[12]; header[5]=1;
        bytes.write(header); bytes.write(label.length); bytes.write(label);
        bytes.write(new byte[]{5,'l','o','c','a','l',0,0,1,0,1});
        return bytes.toByteArray();
    }
    @SuppressWarnings("deprecation")
    static void probe(NetworkInterface iface, Inet4Address address, boolean local, boolean legacy) throws IOException {
        log("\nmode bind="+(local?"local-IP":"wildcard")+" API="+(legacy?"setInterface":"setNetworkInterface"));
        var group=new InetSocketAddress("224.0.0.251",5353);
        try(var socket=new MulticastSocket(null)) {
            boolean reuse=step("SO_REUSEADDR",()->socket.setReuseAddress(true));
            boolean bound=step("bind UDP/5353",()->socket.bind(local?new InetSocketAddress(address,5353):new InetSocketAddress(5353)));
            boolean selected=step("IP_MULTICAST_IF",()->{if(legacy)socket.setInterface(address);else socket.setNetworkInterface(iface);});
            boolean joined=step("IP_ADD_MEMBERSHIP",()->socket.joinGroup(group,iface));
            step("IP_MULTICAST_TTL",()->socket.setTimeToLive(255));
            step("IP_MULTICAST_LOOP",()->socket.setOption(StandardSocketOptions.IP_MULTICAST_LOOP,true));
            if(reuse && bound && selected && joined) {
                byte[] query=query();
                if(step("send mDNS query",()->socket.send(new DatagramPacket(query,query.length,group)))) {
                    long deadline=System.nanoTime()+1_500_000_000L;
                    socket.setSoTimeout(150);
                    boolean received=false;
                    while(System.nanoTime()<deadline) {
                        var packet=new DatagramPacket(new byte[2048],2048);
                        try { socket.receive(packet);
                            if(Arrays.equals(query,Arrays.copyOf(packet.getData(),packet.getLength()))) {
                                log("  local loopback: OK source="+packet.getSocketAddress()); received=true; break;
                            }
                        } catch(SocketTimeoutException ignored) {}
                    }
                    if(!received)log("  local loopback: NOT OBSERVED");
                }
            } else log("  send/receive skipped (setup failed)");
            if(joined)step("IP_DROP_MEMBERSHIP",()->socket.leaveGroup(group,iface));
        }
    }

    static void probeChannel(NetworkInterface iface, Inet4Address address, boolean local,
                             boolean explicitInterface) throws IOException {
        log("\nmode bind="+(local?"local-IP":"wildcard")+
            " API=DatagramChannel.open(INET) select="+(explicitInterface?"explicit":"default"));
        var group=new InetSocketAddress("224.0.0.251",5353);
        var bindAddress=new InetSocketAddress(local?address:InetAddress.getByAddress(new byte[4]),5353);
        try(var channel=DatagramChannel.open(StandardProtocolFamily.INET)) {
            boolean reuse=step("SO_REUSEADDR",()->channel.setOption(StandardSocketOptions.SO_REUSEADDR,true));
            boolean bound=step("bind UDP/5353",()->channel.bind(bindAddress));
            boolean selected=explicitInterface
                ?step("IP_MULTICAST_IF",()->channel.setOption(StandardSocketOptions.IP_MULTICAST_IF,iface)):true;
            if(!explicitInterface)log("  IP_MULTICAST_IF: NOT SET (control)");
            MembershipKey[] key=new MembershipKey[1];
            boolean joined=step("IP_ADD_MEMBERSHIP",()->key[0]=channel.join(group.getAddress(),iface));
            boolean ttl=step("IP_MULTICAST_TTL",()->channel.setOption(StandardSocketOptions.IP_MULTICAST_TTL,255));
            boolean loop=step("IP_MULTICAST_LOOP",()->channel.setOption(StandardSocketOptions.IP_MULTICAST_LOOP,true));
            if(reuse && bound && selected && joined && ttl && loop) {
                byte[] payload=query();
                if(step("send mDNS query",()->{
                    int sent=channel.send(ByteBuffer.wrap(payload),group);
                    if(sent!=payload.length)throw new IOException("Short send: "+sent);
                })) {
                    try(var selector=Selector.open()) {
                        channel.configureBlocking(false);
                        channel.register(selector,SelectionKey.OP_READ);
                        long deadline=System.nanoTime()+1_500_000_000L;
                        boolean received=false;
                        ByteBuffer buffer=ByteBuffer.allocate(2048);
                        while(System.nanoTime()<deadline) {
                            if(selector.select(150)==0)continue;
                            selector.selectedKeys().clear();
                            buffer.clear();
                            SocketAddress sender=channel.receive(buffer);
                            if(sender==null)continue;
                            buffer.flip();
                            byte[] data=new byte[buffer.remaining()];
                            buffer.get(data);
                            if(Arrays.equals(payload,data)) {
                                log("  local loopback: OK source="+sender);
                                received=true; break;
                            }
                        }
                        if(!received)log("  local loopback: NOT OBSERVED");
                    }
                }
            } else log("  send/receive skipped (setup failed)");
            if(joined)step("IP_DROP_MEMBERSHIP",()->key[0].drop());
        }
    }

    public static void main(String[] args) throws Exception {
        try(var output=new PrintStream(new FileOutputStream(args.length>0?args[0]:"java-report.txt"),true,StandardCharsets.UTF_8)) {
            report=output;
            log("Java="+System.getProperty("java.version")+" VM="+System.getProperty("java.vm.name")+" OS="+System.getProperty("os.version")+" arch="+System.getProperty("os.arch"));
            log("preferIPv4Stack="+System.getProperty("java.net.preferIPv4Stack")+" preferIPv6Addresses="+System.getProperty("java.net.preferIPv6Addresses"));
            var networks=NetworkInterface.getNetworkInterfaces();
            if(networks==null){log("No interfaces");return;}
            for(var iface:Collections.list(networks)) {
                try {
                    log("\nAdapter "+iface.getName()+" "+iface.getDisplayName()+" index="+iface.getIndex()+" up="+iface.isUp()+" multicast="+iface.supportsMulticast());
                    if(!iface.isUp()||iface.isLoopback()||!iface.supportsMulticast())continue;
                    for(var address:Collections.list(iface.getInetAddresses())) {
                        if(!(address instanceof Inet4Address ipv4)||ipv4.isLoopbackAddress()||ipv4.isAnyLocalAddress())continue;
                        log(" IPv4="+ipv4.getHostAddress());
                        for(boolean local:new boolean[]{false,true})for(boolean legacy:new boolean[]{false,true}) {
                            try {probe(iface,ipv4,local,legacy);}catch(Exception e){log("probe FAIL "+e);e.printStackTrace(report);}
                        }
                        for(boolean local:new boolean[]{false,true})for(boolean explicit:new boolean[]{true,false}) {
                            try {probeChannel(iface,ipv4,local,explicit);}catch(Exception e){log("channel probe FAIL "+e);e.printStackTrace(report);}
                        }
                    }
                }catch(Exception e){log("adapter FAIL "+e);e.printStackTrace(report);}
            }
            log("\nLocal loopback is not proof of remote delivery. No settings changed.");
        }
    }
}
