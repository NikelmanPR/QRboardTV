import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;

// Run from the project root using JDK 17. Existing verified files work offline.
class PrepareVoice {
    static String digest(Path p) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(Files.newInputStream(p), md)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    static void fetch(String dir, String url, String sha) throws Exception {
        Path p = Path.of(dir, url.substring(url.lastIndexOf('/') + 1));
        if (!Files.exists(p)) {
            Files.createDirectories(p.getParent());
            Path tmp = Files.createTempFile(p.getParent(), "voice-", ".part");
            try {
                var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(java.time.Duration.ofSeconds(30)).build();
                var request = HttpRequest.newBuilder(URI.create(url))
                        .timeout(java.time.Duration.ofMinutes(10)).build();
                var r = client.send(request, HttpResponse.BodyHandlers.ofFile(tmp));
                if (r.statusCode() != 200 || !sha.equals(digest(tmp)))
                    throw new IOException("HTTP " + r.statusCode() + " or SHA-256 mismatch: " + url);
                Files.move(tmp, p);
            } finally { Files.deleteIfExists(tmp); }
        }
        if (!sha.equals(digest(p))) throw new IOException("SHA-256 mismatch: " + p);
        System.out.println("SHA-256 OK " + p);
    }

    public static void main(String[] args) throws Exception {
        String maven = "https://repo.maven.apache.org/maven2/";
        String models = "https://alphacephei.com/vosk/models/";
        fetch("libs", maven + "com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar",
                "ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad");
        fetch("libs", maven + "net/java/dev/jna/jna/5.18.1/jna-5.18.1.aar",
                "7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0");
        fetch("src/main/assets", models + "vosk-model-small-en-us-0.15.zip",
                "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498");
        fetch("src/main/assets", models + "vosk-model-small-ru-0.22.zip",
                "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4");
    }
}
