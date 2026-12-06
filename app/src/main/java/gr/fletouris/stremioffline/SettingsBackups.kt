package gr.fletouris.stremioffline

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object SettingsBackups {
    const val MAX_ARCHIVE = 1024 * 1024
    const val MAX_MESSAGE = 2 * MAX_ARCHIVE
    private const val MAX_CLIENTS = 64
    private const val SERVER_FILE = "server.backup"
    private val idPattern = Regex("[A-Za-z0-9_-]{43}")
    private val random = SecureRandom()
    private val prefs by lazy { Core.app.getSharedPreferences("config-backup", 0) }
    private val identity by lazy { loadIdentity() }
    val directory get() = File(Core.app.noBackupFilesDir, "nemesis-settings-backups")
    val id get() = digest(identity.public.encoded)
    val serverBackupExists get() = File(directory, SERVER_FILE).isFile
    val clientCount get() = directory.listFiles().orEmpty().count { it.extension == "backup" && idPattern.matches(it.nameWithoutExtension) }

    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun decode(text: String) = Base64.getUrlDecoder().decode(text)
    fun digest(bytes: ByteArray) = encode(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun revision(blob: String) = if (blob.isEmpty()) "" else digest(blob.toByteArray(Charsets.UTF_8))

    private fun loadIdentity(): KeyPair {
        val saved = prefs.getString("identity", null)
        if (saved != null) {
            val stored = JSONObject(Vault.open(saved))
            val factory = KeyFactory.getInstance("EC")
            return KeyPair(factory.generatePublic(X509EncodedKeySpec(decode(stored.getString("public")))),
                factory.generatePrivate(PKCS8EncodedKeySpec(decode(stored.getString("private")))))
        }
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val stored = JSONObject().put("public", encode(pair.public.encoded)).put("private", encode(pair.private.encoded))
        check(prefs.edit().putString("identity", Vault.seal(stored.toString())).commit())
        return pair
    }

    private fun cipher(mode: Int, iv: ByteArray): Cipher {
        val key = MessageDigest.getInstance("SHA-256").digest("Nemesis device archive v1".toByteArray() + identity.private.encoded)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(id.toByteArray(Charsets.UTF_8))
        }
    }

    private fun encrypt(bytes: ByteArray): String {
        require(bytes.size <= MAX_ARCHIVE) { "Settings exceed the backup size limit." }
        val iv = ByteArray(12).also(random::nextBytes)
        return encode(iv + cipher(Cipher.ENCRYPT_MODE, iv).doFinal(bytes))
    }

    private fun decrypt(blob: String): ByteArray {
        val bytes = decode(blob)
        require(bytes.size in 29..(MAX_ARCHIVE + 28))
        return cipher(Cipher.DECRYPT_MODE, bytes.copyOfRange(0, 12)).doFinal(bytes, 12, bytes.size - 12)
    }

    private fun write(file: File, blob: String) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(blob.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (error: Exception) {
            atomic.failWrite(stream)
            throw error
        }
    }

    private fun read(file: File): String = try {
        AtomicFile(file).openRead().use {
            check(it.channel.size() <= MAX_MESSAGE)
            it.readBytes().toString(Charsets.UTF_8)
        }
    } catch (error: java.io.FileNotFoundException) {
        if (file.exists() || File(file.path + ".bak").exists()) throw error
        ""
    }

    @Synchronized fun saveServer() {
        val bytes = SettingsArchive.snapshot()
        val next = digest(bytes)
        val file = File(directory, SERVER_FILE)
        if (next != prefs.getString("serverDigest", null) || !file.isFile) {
            write(file, encrypt(bytes))
            check(prefs.edit().putString("serverDigest", next).commit())
        }
    }

    private fun signaturePayload(id: String, expected: String, blob: String) =
        "Nemesis backup v1\n$id\n$expected\n${revision(blob)}".toByteArray(Charsets.UTF_8)

    /** A pairing key opens the server, and the installation signature authorizes a write to its own record. */
    @Synchronized fun serve(id: String, upload: JSONObject?): JSONObject {
        require(idPattern.matches(id))
        val file = File(directory, "$id.backup")
        val previous = read(file)
        val current = revision(previous)
        if (upload == null) return JSONObject().put("revision", current).put("blob", previous)

        val expected = upload.getString("expected")
        val blob = upload.getString("blob")
        val publicKey = decode(upload.getString("publicKey"))
        val signature = decode(upload.getString("signature"))
        require(blob.length <= MAX_MESSAGE && decode(blob).size in 29..(MAX_ARCHIVE + 28))
        require(publicKey.size <= 256 && signature.size <= 128 && id == digest(publicKey))
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKey))
        val valid = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(key)
            update(signaturePayload(id, expected, blob))
        }.verify(signature)
        require(valid)
        if (current != expected) return JSONObject().put("conflict", true)
        if (previous.isEmpty() && clientCount >= MAX_CLIENTS) return JSONObject().put("full", true)
        write(file, blob)
        return JSONObject().put("revision", revision(blob))
    }

    fun synchronize(scope: String, restore: Boolean, exchange: (JSONObject?) -> JSONObject): String {
        val remote = exchange(null)
        val revision = remote.getString("revision")
        val blob = remote.getString("blob")
        require(revision == revision(blob))
        val sameServer = prefs.getString("scope", "") == scope
        val lastLocal = prefs.getString("localDigest", "").orEmpty().takeIf { sameServer }.orEmpty()
        val lastRemote = prefs.getString("remoteRevision", "").orEmpty().takeIf { sameServer }.orEmpty()
        val bytes = SettingsArchive.snapshot()
        val local = digest(bytes)

        if (restore) require(blob.isNotEmpty()) { "The server has no backup for this device." }
        if (blob.isNotEmpty() && (restore || !SettingsArchive.configExists || lastLocal.isEmpty() ||
                    (local == lastLocal && revision != lastRemote))) {
            SettingsArchive.restore(decrypt(blob))
            checkpoint(scope, digest(SettingsArchive.snapshot()), revision)
            return "Device settings restored"
        }
        if (blob.isNotEmpty() && local == lastLocal && revision == lastRemote) return "Device settings synchronized"

        val encrypted = encrypt(bytes)
        val signed = Signature.getInstance("SHA256withECDSA").apply {
            initSign(identity.private)
            update(signaturePayload(id, revision, encrypted))
        }.sign()
        val result = exchange(JSONObject().put("expected", revision).put("blob", encrypted)
            .put("publicKey", encode(identity.public.encoded)).put("signature", encode(signed)))
        check(!result.optBoolean("conflict")) { "The backup changed during sync. Try again." }
        check(!result.optBoolean("full")) { "The server backup folder has reached its device limit." }
        check(result.getString("revision") == revision(encrypted))
        checkpoint(scope, local, revision(encrypted))
        return "Device settings backed up"
    }

    private fun checkpoint(scope: String, local: String, remote: String) {
        check(prefs.edit().putString("scope", scope).putString("localDigest", local).putString("remoteRevision", remote).commit())
    }
}
