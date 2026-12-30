package in.home.tvremote;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;
import javax.security.auth.x500.X500Principal;

/**
 * Google's Android TV Remote protocol, version 2: protobuf messages over TLS. Port 6467 pairs using a code
 * shown on the TV; port 6466 then takes key presses and links, and reports power, volume and which app is open.
 */
class GoogleRemote {
    interface Listener { void on(String event, String value); }
    interface Done { void done(boolean ok); }

    private static final String TAG = "TvRemote";
    private static final int FEATURES = 1 | 2 | 4 | 8 | 32 | 64 | 512; // ping, keys, current app, voice, power, volume, links
    private final SavedTvs tvs;
    private final Map<String, String> names = new ConcurrentHashMap<>(); // as the TVs call themselves, by address
    private final TvFinder finder;
    private final Listener listener;
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private volatile Thread session, pairing;
    private volatile Socket sessionSocket, pairingSocket;
    private volatile boolean ready;
    private volatile String refusedAt = ""; // where a paired TV turned this phone away, on the latest try
    private final LinkedBlockingQueue<String> codes = new LinkedBlockingQueue<>();

    GoogleRemote(SharedPreferences prefs, TvFinder finder, Listener listener) {
        this.tvs = new SavedTvs(prefs);
        this.finder = finder;
        this.listener = listener;
    }

    boolean isPaired() { return !tvs.getAll().isEmpty(); }
    List<SavedTv> pairedTvs() { return tvs.getAll(); }

    /** The key of the TV in use, or used last. Empty if none is paired. */
    String pairedTv() { return isPaired() ? tvs.getAll().get(0).getKey() : ""; }

    // ---- Everyday connection ----

    /** Connects to whichever paired TV is here, and keeps reconnecting to it until stopped. */
    void start() { start(true); }

    /** Connects to this TV and no other. */
    synchronized void use(String key) {
        stop();
        tvs.use(key, "", "");
        start(false);
    }

    void rename(String key, String name) { tvs.rename(key, name); }

    private synchronized void start(boolean anyTv) {
        if (session != null || !isPaired()) return;
        Thread t = new Thread(() -> {
            int refused = 0;
            boolean any = anyTv;
            while (session == Thread.currentThread()) {
                refusedAt = "";
                try {
                    SSLSocket s = findPairedTv(any);
                    refused = 0;
                    any = false;
                    listener.on("found", "");
                    run(s);
                } catch (Exception e) {
                    Log.i(TAG, "session: " + e);
                    if (!refusedAt.isEmpty() && ++refused == 2) listener.on("forgotten", refusedAt);
                }
                close(sessionSocket);
                if (session != Thread.currentThread()) return;
                ready = false;
                listener.on("down", "");
                try { Thread.sleep(1500); } catch (InterruptedException e) { return; }
            }
        }, "tv-session");
        session = t;
        t.start();
    }

    synchronized void stop() {
        Thread t = session;
        session = null;
        ready = false;
        if (t != null) t.interrupt();
        closeLater(sessionSocket);
    }

    /**
     * Tries the saved addresses, then looks for the TV on the network in case its address changed.
     * With several TVs saved, any of them will do until one has been found; after that only that one, even if it goes away.
     */
    private SSLSocket findPairedTv(boolean any) throws Exception {
        List<SavedTv> tvs = this.tvs.getAll();
        if (!any) tvs = tvs.subList(0, 1);
        List<SavedTv> known = new ArrayList<>();
        Set<String> tried = new HashSet<>();
        for (SavedTv tv : tvs) if (!tv.getAddress().isEmpty() && tried.add(tv.getAddress())) known.add(tv);
        final List<SavedTv> wanted = tvs;
        Exception problem = new IOException("no TV found");
        if (!known.isEmpty()) {
            try { return nowUsing(SavedTvsKt.<SSLSocket>connectToOne(known, tv -> connectPaired(tv.getAddress(), wanted), other -> { close(other); return kotlin.Unit.INSTANCE; }, 1500)); }
            catch (InterruptedException e) { throw e; }
            catch (Exception e) { problem = e; }
        }
        for (TvFinder.Tv tv : find(4000)) {
            if (tried.contains(tv.address)) continue;
            try { return nowUsing(connectPaired(tv.address, wanted)); } catch (Exception e) { Log.i(TAG, tv.address + ": " + e); }
        }
        throw problem;
    }

    private SSLSocket nowUsing(SSLSocket s) throws Exception {
        String host = s.getInetAddress().getHostAddress();
        String name = names.get(host);
        tvs.use(keyOf(s), name == null ? "" : name, host);
        return s;
    }

    private SSLSocket connectPaired(String host, List<SavedTv> wanted) throws Exception {
        final String[] here = {""};
        SSLSocket s;
        try { s = connect(host, 6466, tv -> { here[0] = tv; return keyFor(tv); }); }
        catch (SSLException e) {
            // One of ours answers but turns this phone away: it has forgotten the pairing.
            boolean alert = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("alert");
            for (SavedTv tv : wanted) if (alert && tv.getKey().equals(here[0])) refusedAt = host;
            throw e;
        }
        String key = keyOf(s);
        for (SavedTv tv : wanted) if (tv.getKey().equals(key)) return s;
        close(s);
        throw new IOException("not a TV we paired with");
    }

    private List<TvFinder.Tv> find(long millis) throws InterruptedException {
        List<TvFinder.Tv> found = finder.find(millis);
        for (TvFinder.Tv tv : found) names.put(tv.address, tv.name);
        return found;
    }

    private void run(SSLSocket s) throws Exception {
        sessionSocket = s;
        s.setSoTimeout(12000); // the TV pings every 5 seconds
        InputStream in = s.getInputStream();
        int active = FEATURES;
        while (session == Thread.currentThread()) {
            Map<Integer, Object> m = read(in);
            if (m.containsKey(1)) {
                active = FEATURES & (int) number(parse(m, 1), 1);
                Object model = parse(parse(m, 1), 2).get(1);
                String key = keyOf(s);
                for (SavedTv tv : tvs.getAll()) // better than no name
                    if (tv.getKey().equals(key) && tv.getName().isEmpty() && model != null) tvs.use(key, new String((byte[]) model, StandardCharsets.UTF_8), "");
                Out device = new Out().put(3, 1).put(4, "1").put(5, "atvremote").put(6, "1.0.0");
                send(s, new Out().put(1, new Out().put(1, active).put(2, device)));
            } else if (m.containsKey(2)) {
                send(s, new Out().put(2, new Out().put(1, active)));
            } else if (m.containsKey(8)) {
                send(s, new Out().put(9, new Out().put(1, number(parse(m, 8), 1))));
            } else if (m.containsKey(20)) {
                Object app = parse(parse(m, 20), 1).get(12);
                if (app != null) listener.on("app", new String((byte[]) app, StandardCharsets.UTF_8));
            } else if (m.containsKey(30)) { // something on the TV wants to listen
                Log.i(TAG, "voice wanted");
                listener.on("voice", String.valueOf(number(parse(m, 30), 1)));
            } else if (m.containsKey(32)) {
                Log.i(TAG, "voice ended by the TV");
                listener.on("voice-end", "");
            } else if (m.containsKey(40)) {
                if (!ready) listener.on("ready", s.getInetAddress().getHostAddress());
                ready = true;
                listener.on("power", number(parse(m, 40), 1) != 0 ? "on" : "off");
            } else if (m.containsKey(50)) {
                Map<Integer, Object> v = parse(m, 50);
                listener.on("volume", number(v, 8) != 0 ? "muted" : String.valueOf(number(v, 7)));
            }
        }
    }

    // Voice: accept the TV's request, send sound, and say when it's over.
    void acceptVoice(int session) { deliver(new Out().put(30, new Out().put(1, session)), 0, ok -> { }); }
    void sound(int session, byte[] samples) { deliver(new Out().put(31, new Out().put(1, session).put(2, samples)), 0, ok -> { }); }
    void endVoice(int session) { deliver(new Out().put(32, new Out().put(1, session)), 0, ok -> { }); }

    static final int DOWN = 1, UP = 2, PRESS = 3; // a long press is DOWN, then UP when let go

    void key(int code, int direction, Done done) {
        deliver(new Out().put(10, new Out().put(1, code).put(2, direction)), 1500, done);
    }

    /** Opens a link on the TV, waiting a few seconds for the connection if it is just coming back. */
    void open(String link, Done done) {
        deliver(new Out().put(90, new Out().put(1, link)), 8000, done);
    }

    private void deliver(final Out message, final long patience, final Done done) {
        final long until = System.currentTimeMillis() + patience;
        sender.execute(() -> {
            try {
                while (!ready && System.currentTimeMillis() < until) Thread.sleep(50);
                if (!ready) throw new IOException("not connected");
                send(sessionSocket, message);
                done.done(true);
            } catch (Exception e) {
                Log.i(TAG, "send: " + e);
                done.done(false);
            }
        });
    }

    // ---- Pairing ----

    /** Pairs with the TV at this address, or if it is empty, with the one found on the network apart from [except]. */
    synchronized void pair(final String address, final String except) {
        cancelPairing();
        codes.clear();
        Thread t = new Thread(() -> {
            String event = "pair-failed", value = "lost";
            try {
                String host = address;
                if (host.isEmpty()) {
                    List<TvFinder.Tv> found = find(6000);
                    found.removeIf(tv -> tv.address.equals(except));
                    if (found.isEmpty()) found = finder.scan(except);
                    if (found.size() == 1) host = found.get(0).address;
                    else if (found.isEmpty()) value = "notfound";
                    else { event = "choose"; value = TvFinder.toJson(found); }
                }
                if (!host.isEmpty()) {
                    if (runPairing(host)) {
                        event = "paired";
                        value = "";
                    } else value = "refused";
                }
            } catch (Exception e) {
                Log.i(TAG, "pairing: " + e);
            }
            close(pairingSocket);
            if (pairing != Thread.currentThread()) return; // cancelled
            pairing = null;
            if (event.equals("paired")) { stop(); start(false); }
            listener.on(event, value);
        }, "tv-pairing");
        pairing = t;
        t.start();
    }

    void enterCode(String code) { codes.add(code); }

    synchronized void cancelPairing() {
        Thread t = pairing;
        pairing = null;
        if (t != null) t.interrupt();
        closeLater(pairingSocket);
    }

    // Closing a TLS socket sends a goodbye, which Android doesn't allow on the main thread.
    private static void closeLater(final Socket s) {
        if (s != null) new Thread(() -> close(s)).start();
    }

    private boolean runPairing(String host) throws Exception {
        SSLSocket s = connect(host, 6467, tv -> SavedTv.OWN_NAME);
        pairingSocket = s;
        s.setSoTimeout(12000);
        InputStream in = s.getInputStream();
        Out hex = new Out().put(1, 3).put(2, 6); // a 6-digit hexadecimal code
        send(s, polo().put(10, new Out().put(1, "atvremote").put(2, ownName())));
        for (;;) {
            Map<Integer, Object> m = read(in);
            if (number(m, 2) != 200) return false;
            if (m.containsKey(11)) send(s, polo().put(20, new Out().put(1, hex).put(3, 1)));
            else if (m.containsKey(20)) send(s, polo().put(30, new Out().put(1, hex).put(2, 1)));
            else if (m.containsKey(31)) break;
        }
        listener.on("pair-code", "");
        RSAPublicKey ours = (RSAPublicKey) keys().getCertificate(SavedTv.OWN_NAME).getPublicKey();
        RSAPublicKey theirs = (RSAPublicKey) s.getSession().getPeerCertificates()[0].getPublicKey();
        for (;;) {
            String code = codes.poll(5, TimeUnit.MINUTES);
            if (code == null) return false;
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (BigInteger n : new BigInteger[] {ours.getModulus(), ours.getPublicExponent(), theirs.getModulus(), theirs.getPublicExponent()}) sha.update(unsigned(n));
            sha.update(new byte[] {(byte) Integer.parseInt(code.substring(2, 4), 16), (byte) Integer.parseInt(code.substring(4, 6), 16)});
            byte[] secret = sha.digest();
            if ((secret[0] & 0xff) != Integer.parseInt(code.substring(0, 2), 16)) { // the first two digits are a check on the rest
                listener.on("wrong-code", "");
                continue;
            }
            send(s, polo().put(40, new Out().put(1, secret)));
            Map<Integer, Object> m = read(in);
            if (number(m, 2) != 200 || !m.containsKey(41)) return false;
            nowUsing(s);
            tvs.paired(keyOf(s));
            return true;
        }
    }

    // ---- Keys and TLS ----

    /** Which of this phone's keys the TV knows. */
    private String keyFor(String tv) {
        for (SavedTv saved : tvs.getAll()) if (saved.getKey().equals(tv)) return saved.getKnows();
        return SavedTv.OWN_NAME;
    }

    /** "TV Remote" and a number of this phone's own. */
    private static String ownName() throws Exception {
        return ((X509Certificate) keys().getCertificate(SavedTv.OWN_NAME)).getSubjectX500Principal().getName().substring("CN=".length());
    }

    private static synchronized KeyStore keys() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(SavedTv.OWN_NAME)) {
            // A TV forgets the phone it knew by a name when another pairs under the same one, so each phone needs its own.
            long number = 1 + (new SecureRandom().nextLong() >>> 1) % 0xffffffffL;
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder(SavedTv.OWN_NAME, KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setCertificateSubject(new X500Principal(String.format(Locale.ROOT, "CN=TV Remote %08x", number)))
                    .setCertificateSerialNumber(BigInteger.valueOf(number))
                    .setCertificateNotBefore(new Date(1577836800000L))
                    .setCertificateNotAfter(new Date(2461449600000L))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE, KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                    .setRandomizedEncryptionRequired(false)
                    .build());
            g.generateKeyPair();
        }
        return ks;
    }

    private interface KeyChoice { String forTv(String key); }

    private static SSLSocket connect(String host, int port, KeyChoice ours) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keys(), null);
        // The TV signs its own certificate. Pairing proves it is the right TV, and its key is remembered and checked after that.
        // The TV shows its certificate first, so by the time it asks for ours we know which TV it is.
        final String[] tv = {""};
        TrustManager any = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] c, String a) { }
            @Override public void checkServerTrusted(X509Certificate[] c, String a) throws CertificateException { tv[0] = keyOf(c[0]); }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        X509KeyManager all = (X509KeyManager) kmf.getKeyManagers()[0];
        KeyManager chosen = new X509KeyManager() {
            @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket s) { return ours.forTv(tv[0]); }
            @Override public PrivateKey getPrivateKey(String alias) { return all.getPrivateKey(alias); }
            @Override public X509Certificate[] getCertificateChain(String alias) { return all.getCertificateChain(alias); }
            @Override public String[] getClientAliases(String type, Principal[] issuers) { return all.getClientAliases(type, issuers); }
            @Override public String[] getServerAliases(String type, Principal[] issuers) { return null; }
            @Override public String chooseServerAlias(String type, Principal[] issuers, Socket s) { return null; }
        };
        SSLContext tls = SSLContext.getInstance("TLSv1.2");
        tls.init(new KeyManager[] {chosen}, new TrustManager[] {any}, null);
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(host, port), 5000);
            plain.setSoTimeout(10000);
            plain.setTcpNoDelay(true);
            SSLSocket s = (SSLSocket) tls.getSocketFactory().createSocket(plain, host, port, true);
            s.startHandshake();
            return s;
        } catch (Exception e) {
            close(plain);
            throw e;
        }
    }

    private static String keyOf(SSLSocket s) throws Exception {
        return keyOf((X509Certificate) s.getSession().getPeerCertificates()[0]);
    }

    private static String keyOf(X509Certificate tv) throws CertificateException {
        try { return Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(tv.getPublicKey().getEncoded()), Base64.NO_WRAP); }
        catch (NoSuchAlgorithmException e) { throw new CertificateException(e); }
    }

    private static void close(Socket s) {
        try { if (s != null) s.close(); } catch (IOException e) { /* already gone */ }
    }

    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        return b[0] == 0 && b.length > 1 ? java.util.Arrays.copyOfRange(b, 1, b.length) : b;
    }

    // ---- Just enough protobuf ----

    private static Out polo() { return new Out().put(1, 2).put(2, 200); } // protocol version 2, status OK

    private static class Out {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();
        Out varint(long v) {
            for (; (v & ~0x7fL) != 0; v >>>= 7) b.write((int) (v & 0x7f) | 0x80);
            b.write((int) v);
            return this;
        }
        Out put(int field, long v) { return varint(field << 3).varint(v); }
        Out put(int field, byte[] v) { varint(field << 3 | 2).varint(v.length); b.write(v, 0, v.length); return this; }
        Out put(int field, String v) { return put(field, v.getBytes(StandardCharsets.UTF_8)); }
        Out put(int field, Out v) { return put(field, v.b.toByteArray()); }
    }

    private static void send(Socket s, Out message) throws IOException {
        byte[] body = message.b.toByteArray();
        Out framed = new Out().varint(body.length);
        framed.b.write(body, 0, body.length);
        synchronized (s) { s.getOutputStream().write(framed.b.toByteArray()); s.getOutputStream().flush(); }
    }

    private static long varint(InputStream in) throws IOException {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int c = in.read();
            if (c < 0) throw new EOFException();
            v |= (long) (c & 0x7f) << shift;
            if (c < 0x80) return v;
        }
        throw new IOException("bad number");
    }

    private static byte[] bytes(InputStream in, long n) throws IOException {
        if (n < 0 || n > 1 << 20) throw new IOException("bad length");
        byte[] b = new byte[(int) n];
        for (int at = 0; at < b.length; ) {
            int got = in.read(b, at, b.length - at);
            if (got < 0) throw new EOFException();
            at += got;
        }
        return b;
    }

    private static Map<Integer, Object> read(InputStream in) throws IOException { return parse(bytes(in, varint(in))); }

    private static Map<Integer, Object> parse(byte[] raw) throws IOException {
        Map<Integer, Object> m = new HashMap<>();
        InputStream in = new java.io.ByteArrayInputStream(raw);
        while (in.available() > 0) {
            long tag = varint(in);
            switch ((int) (tag & 7)) {
                case 0: m.put((int) (tag >> 3), varint(in)); break;
                case 1: bytes(in, 8); break;
                case 2: m.put((int) (tag >> 3), bytes(in, varint(in))); break;
                case 5: bytes(in, 4); break;
                default: throw new IOException("bad field");
            }
        }
        return m;
    }

    private static Map<Integer, Object> parse(Map<Integer, Object> m, int field) throws IOException {
        Object v = m.get(field);
        return v instanceof byte[] ? parse((byte[]) v) : new HashMap<>();
    }

    private static long number(Map<Integer, Object> m, int field) {
        Object v = m.get(field);
        return v instanceof Long ? (Long) v : 0;
    }
}
