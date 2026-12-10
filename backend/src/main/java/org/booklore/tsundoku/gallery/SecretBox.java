package org.booklore.tsundoku.gallery;

import lombok.extern.slf4j.Slf4j;
import org.booklore.config.AppProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/**
 * Encrypts integration secrets (Prowlarr keys and the like) before they reach the database, so a
 * database dump or backup alone does not give them away (hl-67n.105). The key is a random 256-bit
 * file in the data folder, made on first use and readable by the app only; TSUNDOKU_SECRETS_KEY
 * (base64) replaces it where the data folder is not private. Losing the key loses the secrets: the
 * admin then enters them again; nothing else breaks.
 */
@Slf4j
@Component
public class SecretBox {

    static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final Path keyFile;
    private volatile SecretKeySpec key;

    @org.springframework.beans.factory.annotation.Autowired
    public SecretBox(AppProperties app) {
        this(Path.of(app.getPathConfig(), "tsundoku", "integration-secrets.key"));
    }

    SecretBox(Path keyFile) {
        this.keyFile = keyFile;
    }

    public String seal(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt an integration secret", e);
        }
    }

    /** Throws when the key has changed since the value was sealed; callers treat that as "not set". */
    public String open(String sealed) throws GeneralSecurityException {
        if (sealed == null || !sealed.startsWith(PREFIX)) {
            throw new GeneralSecurityException("Not a sealed value");
        }
        byte[] in = Base64.getDecoder().decode(sealed.substring(PREFIX.length()));
        if (in.length <= IV_BYTES) {
            throw new GeneralSecurityException("Sealed value too short");
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
        return new String(c.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
    }

    private SecretKeySpec key() {
        SecretKeySpec k = key;
        if (k == null) {
            synchronized (this) {
                if (key == null) {
                    key = new SecretKeySpec(loadOrCreate(), "AES");
                }
                k = key;
            }
        }
        return k;
    }

    private byte[] loadOrCreate() {
        String fromEnv = System.getenv("TSUNDOKU_SECRETS_KEY");
        if (fromEnv != null && !fromEnv.isBlank()) {
            byte[] k = Base64.getDecoder().decode(fromEnv.trim());
            if (k.length != 32) {
                throw new IllegalStateException("TSUNDOKU_SECRETS_KEY must be 32 bytes, base64");
            }
            return k;
        }
        try {
            if (Files.exists(keyFile)) {
                return readKey();
            }
            Path dir = keyFile.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            byte[] k = new byte[32];
            random.nextBytes(k);
            try {
                writeOwnerOnly(Base64.getEncoder().encode(k));
            } catch (FileAlreadyExistsException raced) {
                return readKey();
            }
            log.info("Made a new key for integration secrets at {}", keyFile);
            return k;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read or create " + keyFile, e);
        }
    }

    /** Created owner-only from the start, so the key is never readable by others, even for a moment. */
    private void writeOwnerOnly(byte[] bytes) throws IOException {
        try (SeekableByteChannel ch = openOwnerOnly()) {
            ByteBuffer buf = ByteBuffer.wrap(bytes);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
        }
    }

    private SeekableByteChannel openOwnerOnly() throws IOException {
        Set<OpenOption> opts = Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try {
            return Files.newByteChannel(keyFile, opts,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException notPosix) {
            log.warn("Could not restrict {} to its owner on this file system", keyFile);
            return Files.newByteChannel(keyFile, opts);
        }
    }

    private byte[] readKey() throws IOException {
        byte[] k = Base64.getDecoder().decode(Files.readString(keyFile).trim());
        if (k.length != 32) {
            throw new IllegalStateException(keyFile + " does not hold a 256-bit key");
        }
        return k;
    }
}
