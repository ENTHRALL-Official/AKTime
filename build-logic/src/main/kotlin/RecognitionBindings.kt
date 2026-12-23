import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.*
import org.objectweb.asm.*
import java.io.File
import java.security.MessageDigest
import java.util.zip.*

/**
 * The APK contains Java bytecode only. Replace the libraries' static name-based
 * linker calls with absolute paths to the verified, private ABI package.
 * JNI class names, signatures and the native binaries are unchanged.
 */
@CacheableTask
abstract class RecognitionBindings : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val archives:ConfigurableFileCollection
    @get:OutputFile abstract val output:RegularFileProperty

    private val checksums=mapOf(
        "tesseract4android-4.9.0.aar" to "bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a",
        "vosk-android-0.3.75.aar" to "ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad",
        "jna-5.18.1.aar" to "7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0"
    )
    private fun redirect(code:ByteArray):ByteArray {
        val reader=ClassReader(code)
        val writer=ClassWriter(reader,0)
        reader.accept(object:ClassVisitor(Opcodes.ASM9,writer) {
            override fun visitMethod(access:Int,name:String,descriptor:String,signature:String?,exceptions:Array<out String>?):MethodVisitor {
                val delegate=super.visitMethod(access,name,descriptor,signature,exceptions)
                return object:MethodVisitor(Opcodes.ASM9,delegate) {
                    override fun visitMethodInsn(opcode:Int,owner:String,method:String,desc:String,isInterface:Boolean) {
                        val bridge="ru/aktime/core/files/NativeBridge"
                        if(owner=="java/lang/System" && method=="loadLibrary" && desc=="(Ljava/lang/String;)V") {
                            super.visitMethodInsn(opcode,bridge,"load",desc,false)
                            return
                        }
                        if(reader.className=="org/vosk/LibVosk" && owner=="com/sun/jna/Native" && method=="register" &&
                            desc=="(Ljava/lang/Class;Ljava/lang/String;)V") {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,bridge,"path","(Ljava/lang/String;)Ljava/lang/String;",false)
                        }
                        super.visitMethodInsn(opcode,owner,method,desc,isInterface)
                    }
                }
            }
        },0)
        return writer.toByteArray()
    }

    @TaskAction fun generate() {
        require(archives.files.map { it.name }.toSet()==checksums.keys)
        val file=output.get().asFile
        file.parentFile.mkdirs()
        ZipOutputStream(file.outputStream().buffered()).use { out ->
            archives.files.sortedBy(File::getName).forEach { aar ->
                val hash=MessageDigest.getInstance("SHA-256").digest(aar.readBytes()).joinToString("") { "%02x".format(it) }
                require(checksums[aar.name]==hash) { "Unexpected recognition dependency $aar" }
                ZipFile(aar).use { zip ->
                    ZipInputStream(zip.getInputStream(zip.getEntry("classes.jar"))).use { jar ->
                        while(true) {
                            val name=jar.nextEntry?.name ?: break
                            if(!name.endsWith(".class") || name.startsWith("META-INF/")) continue
                            out.putNextEntry(ZipEntry(name).also { it.time=0 })
                            out.write(redirect(jar.readBytes()))
                            out.closeEntry()
                        }
                    }
                }
            }
        }
    }
}
