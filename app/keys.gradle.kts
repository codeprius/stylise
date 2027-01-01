// The project comes without signing keys: whoever builds it gets their own, made here once and kept out of git (.gitignore).
// Keep them: an app can only be updated by a version signed with the same key.
//   studio.keystore         signs the phone and watch apps
//   tools/face.keystore     signs the watch faces; web/signing.json is the same key in the form the phone app reads
import java.security.KeyStore
import java.security.PrivateKey
import java.util.Base64

fun makeKey(store: File, alias: String, owner: String) {
    if (store.exists()) return
    val keytool = File(System.getProperty("java.home"), "bin/keytool" + if (System.getProperty("os.name").startsWith("Windows")) ".exe" else "")
    val made = ProcessBuilder(
        keytool.path, "-genkeypair", "-keystore", store.path, "-storetype", "PKCS12", "-storepass", "android", "-keypass", "android",
        "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", "18250", "-dname", "CN=$owner"
    ).redirectErrorStream(true).start()
    val said = made.inputStream.bufferedReader().readText()
    check(made.waitFor() == 0 && store.exists()) { "The signing key ${store.name} could not be made: $said" }
    logger.lifecycle("Made your own signing key ${store.name}. Keep a copy of it.")
}

makeKey(file("studio.keystore"), "studio", "Stylise")
val forFaces = file("../web/signing.json")
if (!forFaces.exists()) {
    val store = file("../tools/face.keystore")
    makeKey(store, "face", "Stylise face")
    val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, "android".toCharArray()) } }
    val cert = keys.getCertificate("face")
    val text = Base64.getEncoder()
    forFaces.writeText("""{"key":"${text.encodeToString((keys.getKey("face", "android".toCharArray()) as PrivateKey).encoded)}","cert":"${text.encodeToString(cert.encoded)}","pub":"${text.encodeToString(cert.publicKey.encoded)}"}""")
}
