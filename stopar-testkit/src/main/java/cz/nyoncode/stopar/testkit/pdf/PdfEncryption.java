package cz.nyoncode.stopar.testkit.pdf;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The standard security handler from the writing side: computes /O, /U (and /OE, /UE, /Perms for
 * AES-256) from a user and an owner password and encrypts stream data with the per-object key.
 * Deterministic: salts and IVs come from a seeded generator, so a test document is the same bytes
 * every run.
 */
public final class PdfEncryption {

    private static final byte[] PADDING = {
            (byte) 0x28, (byte) 0xBF, (byte) 0x4E, (byte) 0x5E, (byte) 0x4E, (byte) 0x75, (byte) 0x8A, (byte) 0x41,
            (byte) 0x64, (byte) 0x00, (byte) 0x4E, (byte) 0x56, (byte) 0xFF, (byte) 0xFA, (byte) 0x01, (byte) 0x08,
            (byte) 0x2E, (byte) 0x2E, (byte) 0x00, (byte) 0xB6, (byte) 0xD0, (byte) 0x68, (byte) 0x3E, (byte) 0x80,
            (byte) 0x2F, (byte) 0x0C, (byte) 0xA9, (byte) 0xFE, (byte) 0x64, (byte) 0x53, (byte) 0x69, (byte) 0x7A};

    private enum Kind {
        RC4_40, RC4_128, AES_128, AES_256
    }

    private static final int PERMISSIONS = -3904;

    private final Kind kind;
    private final String user;
    private final String owner;
    private final Random random = new Random(20260914L);
    private boolean encryptMetadata = true;

    private byte[] key = new byte[0];
    private byte[] o = new byte[0];
    private byte[] u = new byte[0];
    private byte[] oe = new byte[0];
    private byte[] ue = new byte[0];
    private byte[] perms = new byte[0];

    private PdfEncryption(Kind kind, String user, String owner) {
        this.kind = kind;
        this.user = user;
        this.owner = owner;
    }

    /** RC4 with a 40-bit key, revision 2. */
    public static PdfEncryption rc4v40(String user, String owner) {
        return new PdfEncryption(Kind.RC4_40, user, owner);
    }

    /** RC4 with a 128-bit key, revision 3. */
    public static PdfEncryption rc4v128(String user, String owner) {
        return new PdfEncryption(Kind.RC4_128, user, owner);
    }

    /** AES-128 through the StdCF crypt filter, revision 4. */
    public static PdfEncryption aes128(String user, String owner) {
        return new PdfEncryption(Kind.AES_128, user, owner);
    }

    /** AES-256, revision 6. */
    public static PdfEncryption aes256(String user, String owner) {
        return new PdfEncryption(Kind.AES_256, user, owner);
    }

    /** Leaves metadata streams unencrypted ({@code /EncryptMetadata false}), which changes the key. */
    public PdfEncryption withPlainMetadata() {
        this.encryptMetadata = false;
        return this;
    }

    boolean encryptsMetadata() {
        return encryptMetadata;
    }

    /** Computes the keys for a document with this first /ID element. */
    void init(byte[] firstId) {
        if (kind == Kind.AES_256) {
            initAes256();
            return;
        }
        int revision = kind == Kind.RC4_40 ? 2 : kind == Kind.RC4_128 ? 3 : 4;
        int length = kind == Kind.RC4_40 ? 5 : 16;
        byte[] ownerPad = pad(owner.isEmpty() ? user : owner);
        byte[] hash = md5(ownerPad);
        if (revision >= 3) {
            for (int i = 0; i < 50; i++) {
                hash = md5(hash);
            }
        }
        byte[] ownerKey = Arrays.copyOf(hash, length);
        o = rc4(ownerKey, pad(user));
        if (revision >= 3) {
            for (int i = 1; i <= 19; i++) {
                o = rc4(xor(ownerKey, i), o);
            }
        }
        MessageDigest md5 = digest("MD5");
        md5.update(pad(user));
        md5.update(o);
        md5.update(new byte[]{(byte) PERMISSIONS, (byte) (PERMISSIONS >> 8), (byte) (PERMISSIONS >> 16),
                (byte) (PERMISSIONS >> 24)});
        md5.update(firstId);
        if (revision >= 4 && !encryptMetadata) {
            md5.update(new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
        }
        hash = md5.digest();
        if (revision >= 3) {
            for (int i = 0; i < 50; i++) {
                hash = md5(Arrays.copyOf(hash, length));
            }
        }
        key = Arrays.copyOf(hash, length);
        if (revision == 2) {
            u = rc4(key, PADDING);
        } else {
            MessageDigest check = digest("MD5");
            check.update(PADDING);
            check.update(firstId);
            byte[] value = rc4(key, check.digest());
            for (int i = 1; i <= 19; i++) {
                value = rc4(xor(key, i), value);
            }
            u = Arrays.copyOf(value, 32);
        }
    }

    private void initAes256() {
        key = bytes(32);
        byte[] userBytes = user.getBytes(StandardCharsets.UTF_8);
        byte[] ownerBytes = owner.getBytes(StandardCharsets.UTF_8);
        byte[] userValidation = bytes(8);
        byte[] userKeySalt = bytes(8);
        u = concat(hash(userBytes, userValidation, new byte[0]), userValidation, userKeySalt);
        ue = aesNoPadding(hash(userBytes, userKeySalt, new byte[0]), new byte[16], key, true);
        byte[] ownerValidation = bytes(8);
        byte[] ownerKeySalt = bytes(8);
        o = concat(hash(ownerBytes, ownerValidation, u), ownerValidation, ownerKeySalt);
        oe = aesNoPadding(hash(ownerBytes, ownerKeySalt, u), new byte[16], key, true);
        byte[] block = new byte[16];
        for (int i = 0; i < 4; i++) {
            block[i] = (byte) (PERMISSIONS >> (8 * i));
        }
        block[4] = block[5] = block[6] = block[7] = (byte) 0xFF;
        block[8] = (byte) (encryptMetadata ? 'T' : 'F');
        block[9] = 'a';
        block[10] = 'd';
        block[11] = 'b';
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
            perms = cipher.doFinal(block);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The encryption dictionary. */
    String dictionary() {
        String entries = body();
        return encryptMetadata ? entries : entries.substring(0, entries.length() - 2) + "/EncryptMetadata false>>";
    }

    private String body() {
        switch (kind) {
            case RC4_40:
                return "<</Filter/Standard/V 1/R 2/Length 40/P " + PERMISSIONS + "/O " + hex(o) + "/U " + hex(u) + ">>";
            case RC4_128:
                return "<</Filter/Standard/V 2/R 3/Length 128/P " + PERMISSIONS + "/O " + hex(o) + "/U " + hex(u) + ">>";
            case AES_128:
                return "<</Filter/Standard/V 4/R 4/Length 128/P " + PERMISSIONS + "/O " + hex(o) + "/U " + hex(u)
                        + "/CF<</StdCF<</AuthEvent/DocOpen/CFM/AESV2/Length 16>>>>/StmF/StdCF/StrF/StdCF>>";
            default:
                return "<</Filter/Standard/V 5/R 6/Length 256/P " + PERMISSIONS + "/O " + hex(o) + "/U " + hex(u)
                        + "/OE " + hex(oe) + "/UE " + hex(ue) + "/Perms " + hex(perms)
                        + "/CF<</StdCF<</AuthEvent/DocOpen/CFM/AESV3/Length 32>>>>/StmF/StdCF/StrF/StdCF>>";
        }
    }

    /** Encrypts the data of a stream (or a string) of the given object. */
    byte[] encrypt(int number, int generation, byte[] data) {
        if (kind == Kind.AES_256) {
            return aesWithIv(key, data);
        }
        MessageDigest md5 = digest("MD5");
        md5.update(key);
        md5.update(new byte[]{(byte) number, (byte) (number >> 8), (byte) (number >> 16),
                (byte) generation, (byte) (generation >> 8)});
        if (kind == Kind.AES_128) {
            md5.update(new byte[]{0x73, 0x41, 0x6C, 0x54});
        }
        byte[] objectKey = Arrays.copyOf(md5.digest(), Math.min(16, key.length + 5));
        return kind == Kind.AES_128 ? aesWithIv(objectKey, data) : rc4(objectKey, data);
    }

    private byte[] aesWithIv(byte[] aesKey, byte[] data) {
        byte[] iv = bytes(16);
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(iv));
            return concat(iv, cipher.doFinal(data));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Algorithm 2.B of ISO 32000-2. */
    private static byte[] hash(byte[] password, byte[] salt, byte[] userKey) {
        byte[] k = digest("SHA-256").digest(concat(password, salt, userKey));
        byte[] e = new byte[0];
        int round = 0;
        while (round < 64 || (e[e.length - 1] & 0xFF) > round - 32) {
            byte[] unit = concat(password, k, userKey);
            byte[] k1 = new byte[unit.length * 64];
            for (int i = 0; i < 64; i++) {
                System.arraycopy(unit, 0, k1, i * unit.length, unit.length);
            }
            e = aesNoPadding(Arrays.copyOf(k, 16), Arrays.copyOfRange(k, 16, 32), k1, true);
            int sum = 0;
            for (int i = 0; i < 16; i++) {
                sum += e[i] & 0xFF;
            }
            String algorithm = sum % 3 == 0 ? "SHA-256" : sum % 3 == 1 ? "SHA-384" : "SHA-512";
            k = digest(algorithm).digest(e);
            round++;
        }
        return Arrays.copyOf(k, 32);
    }

    private static byte[] aesNoPadding(byte[] aesKey, byte[] iv, byte[] data, boolean encrypt) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"),
                    new IvParameterSpec(iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] bytes(int count) {
        byte[] b = new byte[count];
        random.nextBytes(b);
        return b;
    }

    private static byte[] pad(String password) {
        byte[] bytes = password.getBytes(StandardCharsets.ISO_8859_1);
        byte[] padded = new byte[32];
        int n = Math.min(32, bytes.length);
        System.arraycopy(bytes, 0, padded, 0, n);
        System.arraycopy(PADDING, 0, padded, n, 32 - n);
        return padded;
    }

    private static byte[] xor(byte[] bytes, int value) {
        byte[] out = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            out[i] = (byte) (bytes[i] ^ value);
        }
        return out;
    }

    static byte[] rc4(byte[] rc4Key, byte[] data) {
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) {
            s[i] = i;
        }
        for (int i = 0, j = 0; i < 256; i++) {
            j = (j + s[i] + (rc4Key[i % rc4Key.length] & 0xFF)) & 0xFF;
            int t = s[i];
            s[i] = s[j];
            s[j] = t;
        }
        byte[] out = new byte[data.length];
        for (int n = 0, i = 0, j = 0; n < data.length; n++) {
            i = (i + 1) & 0xFF;
            j = (j + s[i]) & 0xFF;
            int t = s[i];
            s[i] = s[j];
            s[j] = t;
            out[n] = (byte) (data[n] ^ s[(s[i] + s[j]) & 0xFF]);
        }
        return out;
    }

    private static byte[] md5(byte[] data) {
        return digest("MD5").digest(data);
    }

    private static MessageDigest digest(String algorithm) {
        try {
            return MessageDigest.getInstance(algorithm);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] concat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        byte[] out = new byte[length];
        int at = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2 + 2).append('<');
        for (byte b : bytes) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.append('>').toString();
    }
}
