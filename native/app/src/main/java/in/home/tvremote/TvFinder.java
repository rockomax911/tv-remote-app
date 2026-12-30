package in.home.tvremote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Finds Android TVs on the home network, and wakes one that has gone to sleep. Call from a background thread. */
class TvFinder {
    static class Tv {
        final String name, address;
        Tv(String name, String address) { this.name = name; this.address = address; }
    }

    private final NsdManager nsd;

    TvFinder(Context context) { nsd = context.getSystemService(NsdManager.class); }

    /** Returns shortly after the first TV answers, or empty once the time is up. */
    List<Tv> find(long millis) throws InterruptedException {
        final LinkedBlockingQueue<NsdServiceInfo> seen = new LinkedBlockingQueue<>();
        NsdManager.DiscoveryListener search = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo s) { seen.add(s); }
            @Override public void onServiceLost(NsdServiceInfo s) { }
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onStartDiscoveryFailed(String type, int error) { Log.i("TvRemote", "search failed " + error); }
            @Override public void onStopDiscoveryFailed(String type, int error) { }
        };
        List<Tv> found = new ArrayList<>();
        nsd.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, search);
        try {
            long until = System.currentTimeMillis() + millis;
            for (long left; (left = until - System.currentTimeMillis()) > 0; ) {
                NsdServiceInfo s = seen.poll(left, TimeUnit.MILLISECONDS);
                if (s == null) break;
                Tv tv = resolve(s, Math.max(1500, left));
                if (tv == null) continue;
                boolean known = false;
                for (Tv t : found) known |= t.address.equals(tv.address);
                if (!known) found.add(tv);
                until = Math.min(until, System.currentTimeMillis() + 1500); // a moment more for any other TVs
            }
        } finally {
            try { nsd.stopServiceDiscovery(search); } catch (IllegalArgumentException e) { /* never started */ }
        }
        return found;
    }

    private Tv resolve(NsdServiceInfo service, long millis) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        final Tv[] tv = new Tv[1];
        nsd.resolveService(service, new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo s, int error) { done.countDown(); }
            @Override public void onServiceResolved(NsdServiceInfo s) {
                if (s.getHost() != null) tv[0] = new Tv(s.getServiceName(), s.getHost().getHostAddress());
                done.countDown();
            }
        });
        done.await(millis, TimeUnit.MILLISECONDS);
        return tv[0];
    }

    /** For networks that don't pass on the search: asks every address near this phone's own. Without names, as nothing gives them. */
    List<Tv> scan(String except) throws InterruptedException {
        final List<Tv> found = Collections.synchronizedList(new ArrayList<>());
        final Set<String> asked = new HashSet<>(); // two connections can be on the same network
        ExecutorService many = Executors.newFixedThreadPool(64);
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) continue;
                for (InterfaceAddress a : network.getInterfaceAddresses()) {
                    final byte[] own = a.getAddress().getAddress();
                    if (own.length != 4 || !a.getAddress().isSiteLocalAddress()) continue;
                    for (int i = 1; i < 255; i++) {
                        final byte[] other = own.clone();
                        other[3] = (byte) i;
                        final InetAddress to = InetAddress.getByAddress(other);
                        if (other[3] == own[3] || to.getHostAddress().equals(except) || !asked.add(to.getHostAddress())) continue;
                        many.execute(() -> {
                            try (Socket s = new Socket()) {
                                s.connect(new InetSocketAddress(to, 6467), 700);
                                found.add(new Tv("", to.getHostAddress()));
                            } catch (java.io.IOException e) { /* nothing there */ }
                        });
                    }
                }
            }
        } catch (java.io.IOException e) { Log.i("TvRemote", "scan: " + e); }
        many.shutdown();
        try { many.awaitTermination(8, TimeUnit.SECONDS); } finally { many.shutdownNow(); }
        return new ArrayList<>(found);
    }

    static String toJson(List<Tv> tvs) {
        JSONArray list = new JSONArray();
        try {
            for (Tv t : tvs) list.put(new JSONObject().put("name", t.name).put("address", t.address));
        } catch (JSONException e) { throw new IllegalStateException(e); }
        return list.toString();
    }

    /** Wake-on-LAN: the TV's hardware address, 16 times over, sent to everyone on the network. */
    static void wake(String mac) {
        try (DatagramSocket socket = new DatagramSocket()) {
            String[] parts = mac.split(":");
            byte[] packet = new byte[6 + 16 * 6];
            for (int i = 0; i < packet.length; i++) packet[i] = i < 6 ? (byte) 0xff : (byte) Integer.parseInt(parts[i % 6], 16);
            socket.setBroadcast(true);
            // Some routers only pass on one kind of broadcast, and some TVs only listen on one of the two usual ports.
            List<InetAddress> everyone = new ArrayList<>();
            everyone.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) continue;
                for (InterfaceAddress a : network.getInterfaceAddresses()) if (a.getBroadcast() != null) everyone.add(a.getBroadcast());
            }
            for (int i = 0; i < 3; i++) {
                for (InetAddress to : everyone) for (int port : new int[] {9, 7}) {
                    try { socket.send(new DatagramPacket(packet, packet.length, to, port)); } catch (java.io.IOException e) { Log.i("TvRemote", "wake " + to + ": " + e); }
                }
                Thread.sleep(100);
            }
        } catch (Exception e) {
            Log.i("TvRemote", "wake: " + e);
        }
    }
}
