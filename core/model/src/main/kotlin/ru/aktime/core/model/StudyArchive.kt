package ru.aktime.core.model

import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.*
import kotlinx.serialization.json.Json

/** Манифест и каждый файл проходят отдельную проверку подлинности до импорта. */
object StudyArchive {
    private const val maxBytes=24*1024*1024
    private const val magic=0x414b5401
    private val random=SecureRandom()

    private fun key(password:CharArray,salt:ByteArray):SecretKeySpec {
        require(password.size in 12..256)
        val spec=PBEKeySpec(password,salt,600000,256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES") }
        finally { spec.clearPassword() }
    }
    private fun crypt(mode:Int,key:SecretKeySpec,iv:ByteArray,body:ByteArray,id:String):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode,key,GCMParameterSpec(128,iv))
        cipher.updateAAD(("AKT1/"+id).toByteArray())
        return cipher.doFinal(body)
    }
    private fun verify(id:String,bytes:ByteArray) {
        val sha=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(id.substringBefore('.')==sha && id.matches(Regex("[a-f0-9]{64}[.][a-z0-9]{1,8}")))
    }
    fun export(out:OutputStream,password:CharArray,data:StudyCopy,load:(String)->ByteArray) {
        val stream=DataOutputStream(out)
        val salt=ByteArray(16).also(random::nextBytes)
        val key=key(password,salt)
        stream.writeInt(magic)
        stream.write(salt)
        fun write(id:String,bytes:ByteArray) {
            require(bytes.size<=maxBytes)
            val iv=ByteArray(12).also(random::nextBytes)
            val result=crypt(Cipher.ENCRYPT_MODE,key,iv,bytes,id)
            stream.write(iv)
            stream.writeInt(result.size)
            stream.write(result)
        }
        write("manifest",Json.encodeToString(data).toByteArray())
        data.files.forEach { id -> val b=load(id);verify(id,b);write(id,b) }
        stream.flush()
    }
    fun read(input:InputStream,password:CharArray,save:(String,ByteArray)->Unit):StudyCopy {
        val stream=DataInputStream(input)
        require(stream.readInt()==magic)
        fun bytes(size:Int)=ByteArray(size).also { stream.readFully(it) }
        val key=key(password,bytes(16))
        fun block(id:String):ByteArray {
            val iv=bytes(12)
            val size=stream.readInt()
            require(size in 16..maxBytes+16)
            return crypt(Cipher.DECRYPT_MODE,key,iv,bytes(size),id)
        }
        val data=Json.decodeFromString<StudyCopy>(block("manifest").decodeToString())
        require(data.version==1 && data.files.size<=2048 && data.files.distinct().size==data.files.size)
        var total=0L
        data.files.forEach { id ->
            val b=block(id)
            total+=b.size
            require(total<=512L*1024*1024)
            verify(id,b)
            save(id,b)
        }
        require(stream.read()==-1)
        return data
    }
}
