package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The standard security handler, opened with the empty user password: RC4 from 40 to 128 bits
 * (revisions 2 and 3), crypt filters with RC4 or AES-128 (revision 4) and AES-256 (revisions 5 and
 * 6). A document that only has an owner password opens this way, which is the common case of a PDF
 * "protected" against printing or copying; one with a real user password does not.
 */
@Immutable
final class StandardSecurity {

    private static final byte[] PADDING = {
            (byte) 0x28, (byte) 0xBF, (byte) 0x4E, (byte) 0x5E, (byte) 0x4E, (byte) 0x75, (byte) 0x8A, (byte) 0x41,
            (byte) 0x64, (byte) 0x00, (byte) 0x4E, (byte) 0x56, (byte) 0xFF, (byte) 0xFA, (byte) 0x01, (byte) 0x08,
            (byte) 0x2E, (byte) 0x2E, (byte) 0x00, (byte) 0xB6, (byte) 0xD0, (byte) 0x68, (byte) 0x3E, (byte) 0x80,
            (byte) 0x2F, (byte) 0x0C, (byte) 0xA9, (byte) 0xFE, (byte) 0x64, (byte) 0x53, (byte) 0x69, (byte) 0x7A};

    private static final byte[] SALT = {0x73, 0x41, 0x6C, 0x54};

    static final String PASSWORD_REQUIRED = "user password required";

    /** How strings or streams are encrypted. */
    enum Method {
        NONE, RC4, AES128, AES256
    }

    private final byte[] key;
    private final Method streamMethod;
    private final Method stringMethod;
    private final boolean encryptMetadata;
    /** The object number of the encryption dictionary, whose strings are never encrypted. */
    private final int encryptObject;

    private StandardSecurity(byte[] key, Method streamMethod, Method stringMethod, boolean encryptMetadata, int encryptObject) {
        this.key = key;
        this.streamMethod = streamMethod;
        this.stringMethod = stringMethod;
        this.encryptMetadata = encryptMetadata;
        this.encryptObject = encryptObject;
    }

    /**
     * Sets the handler up from the encryption dictionary.
     *
     * @throws PdfPasswordException when the empty password does not open the document or the
     *                              handler is not the standard one
     */
    static StandardSecurity open(PdfDict encrypt, byte[] firstId, int encryptObject, Resolver resolver) {
        String filter = encrypt.name("Filter", resolver);
        if (!"Standard".equals(filter)) {
            throw new PdfPasswordException("Unsupported security handler " + filter);
        }
        int v = (int) encrypt.integer("V", resolver, 0);
        int r = (int) encrypt.integer("R", resolver, 2);
        boolean encryptMetadata = encrypt.bool("EncryptMetadata", resolver, true);
        byte[] o = bytes(encrypt, "O", resolver);
        byte[] u = bytes(encrypt, "U", resolver);
        int p = (int) encrypt.integer("P", resolver, 0);

        Method streamMethod;
        Method stringMethod;
        int lengthBits = (int) encrypt.integer("Length", resolver, 40);
        if (v == 4 || v == 5) {
            PdfDict filters = encrypt.dict("CF", resolver);
            streamMethod = cryptFilter(filters, encrypt.name("StmF", resolver), resolver);
            stringMethod = cryptFilter(filters, encrypt.name("StrF", resolver), resolver);
            if (v == 4) {
                lengthBits = 128;
            }
        } else if (v == 1 || v == 2 || v == 0) {
            streamMethod = Method.RC4;
            stringMethod = Method.RC4;
            if (v != 2) {
                lengthBits = 40;
            }
        } else {
            throw new PdfPasswordException("Unsupported encryption V " + v);
        }

        byte[] key;
        if (r >= 5) {
            key = aes256Key(r, encrypt, u, resolver);
            if (streamMethod != Method.NONE) {
                streamMethod = Method.AES256;
            }
            if (stringMethod != Method.NONE) {
                stringMethod = Method.AES256;
            }
        } else {
            if (lengthBits < 40 || lengthBits > 128 || lengthBits % 8 != 0) {
                lengthBits = lengthBits <= 16 && lengthBits >= 5 ? lengthBits * 8 : 128;
            }
            key = rc4Key(r, lengthBits / 8, o, p, firstId, encryptMetadata);
            if (!userPasswordMatches(r, key, u, firstId)) {
                throw new PdfPasswordException(PASSWORD_REQUIRED);
            }
        }
        return new StandardSecurity(key, streamMethod, stringMethod, encryptMetadata, encryptObject);
    }

    private static Method cryptFilter(@Nullable PdfDict filters, @Nullable String name, Resolver resolver) {
        if (name == null || name.equals("Identity")) {
            return Method.NONE;
        }
        PdfDict filter = filters == null ? null : filters.dict(name, resolver);
        String method = filter == null ? null : filter.name("CFM", resolver);
        if (method == null || method.equals("None")) {
            return Method.NONE;
        }
        switch (method) {
            case "V2":
                return Method.RC4;
            case "AESV2":
                return Method.AES128;
            case "AESV3":
                return Method.AES256;
            default:
                throw new PdfPasswordException("Unsupported crypt filter " + method);
        }
    }

    private static byte[] bytes(PdfDict dict, String key, Resolver resolver) {
        PdfString value = dict.string(key, resolver);
        return value == null ? new byte[0] : value.bytes;
    }

    // ---------------------------------------------------------------- revisions 2–4

    /** Algorithm 2 of the specification with the empty password. */
    private static byte[] rc4Key(int r, int keyLength, byte[] o, int p, byte[] firstId, boolean encryptMetadata) {
        MessageDigest md5 = digest("MD5");
        md5.update(PADDING);
        md5.update(o, 0, Math.min(32, o.length));
        if (o.length < 32) {
            md5.update(new byte[32 - o.length]);
        }
        md5.update(new byte[]{(byte) p, (byte) (p >> 8), (byte) (p >> 16), (byte) (p >> 24)});
        md5.update(firstId);
        if (r >= 4 && !encryptMetadata) {
            md5.update(new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
        }
        byte[] hash = md5.digest();
        int n = r == 2 ? 5 : Math.min(16, keyLength);
        if (r >= 3) {
            for (int i = 0; i < 50; i++) {
                md5.reset();
                md5.update(hash, 0, n);
                hash = md5.digest();
            }
        }
        return Arrays.copyOf(hash, n);
    }

    /** Algorithms 4 and 5: whether the key computed from the empty password reproduces /U. */
    private static boolean userPasswordMatches(int r, byte[] key, byte[] u, byte[] firstId) {
        if (u.length < 16) {
            // a broken /U cannot be checked; trying to decrypt is better than refusing outright
            return true;
        }
        if (r == 2) {
            byte[] expected = rc4(key, PADDING);
            return Arrays.equals(expected, Arrays.copyOf(u, 32));
        }
        MessageDigest md5 = digest("MD5");
        md5.update(PADDING);
        md5.update(firstId);
        byte[] value = rc4(key, md5.digest());
        byte[] roundKey = new byte[key.length];
        for (int i = 1; i <= 19; i++) {
            for (int k = 0; k < key.length; k++) {
                roundKey[k] = (byte) (key[k] ^ i);
            }
            value = rc4(roundKey, value);
        }
        for (int i = 0; i < 16; i++) {
            if (value[i] != u[i]) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- revisions 5 and 6

    private static byte[] aes256Key(int r, PdfDict encrypt, byte[] u, Resolver resolver) {
        byte[] ue = bytes(encrypt, "UE", resolver);
        if (u.length < 48 || ue.length < 32) {
            throw new PdfPasswordException("Damaged AES-256 encryption dictionary");
        }
        byte[] password = new byte[0];
        byte[] validationSalt = Arrays.copyOfRange(u, 32, 40);
        byte[] keySalt = Arrays.copyOfRange(u, 40, 48);
        byte[] check = r == 5 ? sha256(password, validationSalt) : hash2B(password, validationSalt);
        if (!Arrays.equals(Arrays.copyOf(check, 32), Arrays.copyOf(u, 32))) {
            throw new PdfPasswordException(PASSWORD_REQUIRED);
        }
        byte[] intermediate = r == 5 ? sha256(password, keySalt) : hash2B(password, keySalt);
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Arrays.copyOf(intermediate, 32), "AES"),
                    new IvParameterSpec(new byte[16]));
            return cipher.doFinal(ue, 0, 32);
        } catch (GeneralSecurityException e) {
            throw new PdfSyntaxException("AES-256 not available", e);
        }
    }

    private static byte[] sha256(byte[] password, byte[] salt) {
        MessageDigest sha = digest("SHA-256");
        sha.update(password);
        sha.update(salt);
        return sha.digest();
    }

    /** Algorithm 2.B of ISO 32000-2 for the user password (no user key data mixed in). */
    private static byte[] hash2B(byte[] password, byte[] salt) {
        byte[] k = sha256(password, salt);
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            byte[] e = new byte[0];
            int round = 0;
            while (round < 64 || (e[e.length - 1] & 0xFF) > round - 32) {
                int unit = password.length + k.length;
                byte[] k1 = new byte[unit * 64];
                for (int i = 0; i < 64; i++) {
                    System.arraycopy(password, 0, k1, i * unit, password.length);
                    System.arraycopy(k, 0, k1, i * unit + password.length, k.length);
                }
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Arrays.copyOf(k, 16), "AES"),
                        new IvParameterSpec(Arrays.copyOfRange(k, 16, 32)));
                e = cipher.doFinal(k1);
                int sum = 0;
                for (int i = 0; i < 16; i++) {
                    sum += e[i] & 0xFF;
                }
                switch (sum % 3) {
                    case 0:
                        k = digest("SHA-256").digest(e);
                        break;
                    case 1:
                        k = digest("SHA-384").digest(e);
                        break;
                    default:
                        k = digest("SHA-512").digest(e);
                        break;
                }
                round++;
            }
            return Arrays.copyOf(k, 32);
        } catch (GeneralSecurityException ex) {
            throw new PdfSyntaxException("AES not available", ex);
        }
    }

    // ---------------------------------------------------------------- decryption

    /**
     * Decrypts a stream's data.
     *
     * @param type     the stream's {@code /Type}, since metadata may be left unencrypted
     * @param identity whether the stream names the Identity crypt filter itself
     */
    byte[] decryptStream(byte[] data, int number, int generation, @Nullable String type, boolean identity) {
        if (identity || ("Metadata".equals(type) && !encryptMetadata) || "XRef".equals(type)) {
            return data;
        }
        return decrypt(streamMethod, data, number, generation);
    }

    byte[] decryptString(byte[] data, int number, int generation) {
        if (number == encryptObject) {
            return data;
        }
        return decrypt(stringMethod, data, number, generation);
    }

    private byte[] decrypt(Method method, byte[] data, int number, int generation) {
        switch (method) {
            case NONE:
                return data;
            case RC4:
                return rc4(objectKey(number, generation, false), data);
            case AES128:
                return aes(objectKey(number, generation, true), data);
            default:
                return aes(key, data);
        }
    }

    /** Algorithm 1: the file key extended with the object number and generation. */
    private byte[] objectKey(int number, int generation, boolean aes) {
        MessageDigest md5 = digest("MD5");
        md5.update(key);
        md5.update(new byte[]{(byte) number, (byte) (number >> 8), (byte) (number >> 16),
                (byte) generation, (byte) (generation >> 8)});
        if (aes) {
            md5.update(SALT);
        }
        return Arrays.copyOf(md5.digest(), Math.min(16, key.length + 5));
    }

    /**
     * AES-CBC with the IV in the first block. Bad padding is tolerated and a trailing partial block
     * dropped: what decrypts is still text.
     */
    private static byte[] aes(byte[] key, byte[] data) {
        int blocks = (data.length - 16) / 16 * 16;
        if (blocks <= 0) {
            return new byte[0];
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(data, 0, 16));
            byte[] plain = cipher.doFinal(data, 16, blocks);
            int pad = plain[plain.length - 1] & 0xFF;
            if (pad >= 1 && pad <= 16) {
                for (int i = plain.length - pad; i < plain.length; i++) {
                    if ((plain[i] & 0xFF) != pad) {
                        return plain;
                    }
                }
                return Arrays.copyOf(plain, plain.length - pad);
            }
            return plain;
        } catch (GeneralSecurityException e) {
            throw new PdfSyntaxException("AES decryption failed", e);
        }
    }

    static byte[] rc4(byte[] key, byte[] data) {
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) {
            s[i] = i;
        }
        for (int i = 0, j = 0; i < 256; i++) {
            j = (j + s[i] + (key[i % key.length] & 0xFF)) & 0xFF;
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

    private static MessageDigest digest(String algorithm) {
        try {
            return MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(algorithm + " is part of every JRE", e);
        }
    }
}
