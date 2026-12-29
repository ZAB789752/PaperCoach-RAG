package com.campus.paper.web;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.*;
import java.util.Base64;

final class AccountPassword {
    private static final int WORK=600000;
    private static final SecureRandom RANDOM=new SecureRandom();
    private static byte[] derive(String password,byte[] salt) {
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,WORK,256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch(GeneralSecurityException ex) {
            throw new IllegalStateException("缺少口令校验组件");
        } finally {spec.clearPassword();}
    }
    static String create(String password) {
        if(password==null || password.isBlank() || password.length()<12 || password.length()>128)
            throw new IllegalArgumentException("密码长度应为 12 到 128 个字符");
        byte[] salt=new byte[16]; RANDOM.nextBytes(salt);
        var b=Base64.getEncoder();
        return "pbkdf2-sha256:"+WORK+":"+b.encodeToString(salt)+":"+b.encodeToString(derive(password,salt));
    }
    static boolean matches(String given,String saved) {
        if(given==null || given.length()>128 || saved==null) return false;
        String[] parts=saved.split(":");
        if(parts.length!=4 || !parts[0].equals("pbkdf2-sha256") || !parts[1].equals(String.valueOf(WORK)))return false;
        try {
            var b=Base64.getDecoder();
            return MessageDigest.isEqual(b.decode(parts[3]),derive(given,b.decode(parts[2])));
        }catch(IllegalArgumentException ex){return false;}
    }
}
