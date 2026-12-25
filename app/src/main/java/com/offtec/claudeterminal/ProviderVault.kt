package com.offtec.claudeterminal

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class ProviderVault(private val context:Context) {
    private val prefs=context.getSharedPreferences("provider_vault",Context.MODE_PRIVATE)
    @Synchronized private fun key():javax.crypto.SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(ALIAS,null) as? javax.crypto.SecretKey)?.let{return it}
        val gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }
    fun put(id:String,secret:String){if(secret.isEmpty()){remove(id);return};val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(id.toByteArray(Charsets.UTF_8));val data=c.iv+c.doFinal(secret.toByteArray(Charsets.UTF_8));prefs.edit().putString(id,Base64.encodeToString(data,Base64.NO_WRAP)).commit()}
    fun get(id:String):String {val encoded=prefs.getString(id,null)?:return "";return try{val bytes=Base64.decode(encoded,Base64.NO_WRAP);val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12));c.updateAAD(id.toByteArray(Charsets.UTF_8));String(c.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8)}catch(_:Exception){try{val bytes2=Base64.decode(encoded,Base64.NO_WRAP);val c2=Cipher.getInstance("AES/GCM/NoPadding");c2.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes2,0,12));String(c2.doFinal(bytes2,12,bytes2.size-12),Charsets.UTF_8).also{if(it.isNotEmpty())put(id,it)}}catch(_:Exception){""}}}
    fun remove(id:String){prefs.edit().remove(id).commit()}
    companion object {const val ALIAS="offtec_provider_vault"}
}
