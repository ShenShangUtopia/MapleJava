package com.maplecraft;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;
import java.math.BigInteger;
import java.net.Socket;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.*;

/** Per-room self-signed identity. Invitations pin its certificate, without contacting a CA. */
public final class RoomKeys implements AutoCloseable {
    public final SSLContext tls;public final byte[] pin;private final String alias;
    private RoomKeys(String alias,SSLContext tls,byte[] pin){this.alias=alias;this.tls=tls;this.pin=pin;}
    public static RoomKeys create()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        // Each task owns only its UUID alias; an older cancelled task may still be finishing.
        String alias="maple-room-"+UUID.randomUUID();
        try{
            KeyPairGenerator generator=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                .setCertificateSubject(new X500Principal("CN=MapleJavaDirectRoom"))
                .setCertificateSerialNumber(new BigInteger(63,new SecureRandom()).add(BigInteger.ONE))
                .setCertificateNotBefore(new Date(System.currentTimeMillis()-3600000))
                .setCertificateNotAfter(new Date(System.currentTimeMillis()+7L*24*3600000)).setUserAuthenticationRequired(false).build());
            generator.generateKeyPair();PrivateKey key=(PrivateKey)store.getKey(alias,null);java.security.cert.Certificate[] certificates=store.getCertificateChain(alias);X509Certificate[] chain=Arrays.copyOf(certificates,certificates.length,X509Certificate[].class);
            X509ExtendedKeyManager manager=new X509ExtendedKeyManager(){
                private boolean supports(String type){return type!=null&&type.startsWith(key.getAlgorithm());}
                public String[] getClientAliases(String t,Principal[] p){return null;}public String chooseClientAlias(String[] t,Principal[] p,Socket s){return null;}
                public String[] getServerAliases(String t,Principal[] p){return supports(t)?new String[]{alias}:null;}
                public String chooseServerAlias(String t,Principal[] p,Socket s){return supports(t)?alias:null;}
                public String chooseEngineServerAlias(String t,Principal[] p,SSLEngine e){return supports(t)?alias:null;}
                public X509Certificate[] getCertificateChain(String a){return alias.equals(a)?chain.clone():null;}public PrivateKey getPrivateKey(String a){return alias.equals(a)?key:null;}
            };
            SSLContext tls=SSLContext.getInstance("TLS");tls.init(new KeyManager[]{manager},null,new SecureRandom());return new RoomKeys(alias,tls,MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()));
        }catch(Exception e){try{store.deleteEntry(alias);}catch(Exception ignored){}throw e;}
    }
    @Override public void close(){try{KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);store.deleteEntry(alias);}catch(Exception ignored){}}
}
