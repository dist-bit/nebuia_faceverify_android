# NebuIA FaceVerify · Android

Verificación facial para confirmar que quien autoriza una operación (una transferencia, el alta de un beneficiario, un cambio de datos) es el titular de la cuenta.

**Por seguridad, el cliente no se da cuenta de que se analiza su rostro.** Solo ve una pantalla neutra, "Procesando tu operación · Esto toma unos segundos". No ve la cámara, no hay óvalo, no hay indicaciones y no tiene que hacer gestos. Mientras tanto, la cámara frontal toma una ráfaga de cuadros cuando detecta un rostro, la librería elige los mejores, apaga la cámara y los envía al servidor:

1. **Prueba de vida con varios cuadros**: el servidor vota con todos (una foto, pantalla o máscara se delata en al menos uno) y además comprueba que todos sean de la misma persona.
2. **Comparación 1:1**: con el mejor cuadro, ¿es la misma persona cuyo rostro está registrado?

La app recibe un resultado y decide qué hacer: continuar, pedir un reintento o pedir una validación adicional.

```
App del banco ──► FaceVerify ──► cámara frontal (sin vista) ──► ráfaga: califica cuadros, guarda los mejores
                                                                      │
                     POST nonce ──► POST prueba de vida (3 cuadros) ◄─┤ (en paralelo)
                                    POST comparación 1:1 (el mejor) ◄─┘
                                                     │
App del banco ◄── FaceVerifyResult (estado, votos, similitud, tiempos, equipo, red)
```

> **Cumplimiento.** Que la pantalla no mencione el rostro debe estar cubierto por el aviso de privacidad y el consentimiento que el cliente da al registrar su rostro. Android siempre muestra su indicador de cámara en uso (el punto verde) mientras la cámara está encendida; la librería no lo oculta y apaga la cámara en cuanto tiene los cuadros. Si cumplimiento pide un aviso en cada verificación, se activa con `showPrivacyNotice = true`.

## Requisitos

- Android 7.0 (API 24) o superior, con cámara frontal.
- Procesadores ARM (`arm64-v8a`, `armeabi-v7a`); en la práctica, cualquier celular. Los emuladores x86 no están soportados.
- La app debe usar `ComponentActivity` (o `AppCompatActivity`/`FragmentActivity`) para registrar el contrato del resultado.
- Tamaño que agrega: unos 4 MB por arquitectura (detector de rostro ncnn + modelo de 1 MB).

## Instalación

El repositorio es privado, así que la librería no se publica en JitPack: NebuIA la entrega como un **repositorio Maven en una carpeta** (recomendado) o como un AAR suelto. La guía de integración para el banco está en [docs/Guia-Integracion-FaceVerify-Android.pdf](docs/Guia-Integracion-FaceVerify-Android.pdf).

**Opción A: repositorio Maven local.** Se descomprime `nebuia-faceverify-android-<versión>-maven.zip` en el proyecto, por ejemplo en `libs/maven`, y Gradle resuelve solo las dependencias:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("libs/maven") }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.github.dist-bit:nebuia_faceverify_android:0.1.0")
}
```

**Opción B: AAR.** Se copia `nebuia_faceverify_android-<versión>.aar` a `app/libs/` y, como el AAR no incluye sus dependencias, se agregan a mano:

```kotlin
dependencies {
    implementation(files("libs/nebuia_faceverify_android-0.1.0.aar"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlin:kotlin-parcelize-runtime:1.9.24")
}
```

La librería declara sus permisos (`CAMERA`, `INTERNET`, `ACCESS_NETWORK_STATE`) y pide el de cámara por su cuenta si hace falta.

## Uso

```kotlin
class TransferenciaActivity : ComponentActivity() {

    private val verificar = registerForActivityResult(FaceVerifyContract()) { resultado ->
        bitacora.guardar(resultado.toLogJson())
        when (resultado.status) {
            FaceVerifyStatus.APPROVED -> ejecutarTransferencia()
            FaceVerifyStatus.NO_FACE,
            FaceVerifyStatus.INCONCLUSIVE,
            FaceVerifyStatus.CAPTURE_TIMEOUT,
            FaceVerifyStatus.NETWORK_ERROR -> ofrecerReintento()
            FaceVerifyStatus.CANCELLED -> Unit
            else -> pedirValidacionAdicional()   // suplantación, no coincide, sin registro, etc.
        }
    }

    private fun alConfirmar(folio: String) {
        // El token lo crea el backend del banco (POST /v1/session con la llave de API).
        val token = backend.crearSesionFacial()
        val config = FaceVerifyConfig.forFaceId("https://face.banco.com", token)
        verificar.launch(
            FaceVerifyRequest(
                customerId = cliente.idBiometrico,   // id con el que se registró su rostro
                config = config,
                operationId = folio,
                operationType = "transferencia",
            )
        )
    }
}
```

> **La llave de API del servidor nunca va en la app.** La app recibe de su backend un token de sesión de corta duración y lo pasa en la configuración. `FaceVerifyConfig.forFaceId` lo envía como `Authorization: Bearer <token>`.

### Resultados

| `status` | Qué pasó | Qué hacer |
|---|---|---|
| `APPROVED` | Persona real y es el titular. | Continuar la operación. |
| `REJECTED_SPOOF` | La mayoría de los cuadros fue suplantación, o los cuadros eran de personas distintas. | No continuar; pedir validación adicional. |
| `REJECTED_MISMATCH` | Persona real, pero no es el titular. | No continuar; pedir validación adicional. |
| `NOT_ENROLLED` | El cliente no tiene rostro registrado (404). | Pedir otro factor o enrolar. |
| `NO_FACE` | El servidor no encontró rostro en las fotos. | Reintentar. |
| `INCONCLUSIVE` | La votación de prueba de vida empató. | Reintentar. |
| `CAPTURE_TIMEOUT` | No hubo un rostro utilizable en 20 s. | Reintentar. |
| `CANCELLED` | El cliente canceló. | Regresar a la operación. |
| `CAMERA_PERMISSION_DENIED` | No dio permiso de cámara. | Explicar por qué se necesita. |
| `CAMERA_ERROR` | Sin cámara frontal o no se pudo abrir. | Pedir otro factor. |
| `NETWORK_ERROR` | Sin respuesta después de los reintentos. | Reintentar. |
| `AUTH_ERROR` | Token inválido o vencido, o nonce rechazado (401/403). | Pedir un token nuevo al backend. |
| `SERVER_ERROR` | 5xx, 400 o respuesta con formato desconocido. | Reintentar o pedir otro factor. |

Si la prueba de vida detecta suplantación, el resultado es `REJECTED_SPOOF` aunque la comparación 1:1 coincida.

`FaceVerifyResult` también trae, para la bitácora y el informe del POC:

- `liveness`: `live`, `reason` (`spoof`, `mismatch`, `no_face`, `unclear`), cuadros enviados, votos, código HTTP, intentos, duración y la respuesta completa.
- `match`: `match`, `similarity`, `isSpoof`, código HTTP, intentos, duración y la respuesta completa.
- `timings`: captura, red y total, en milisegundos.
- `uploadBytes`: bytes de imagen enviados (los cuadros de prueba de vida más la foto de la 1:1).
- `rejectedFrames` y `relaxedFrames`: cuántos cuadros se descartaron y por qué (`NO_FACE`, `OFF_CENTER`, `TOO_DARK`...), y cuántos entraron con reglas relajadas. Sirve para entender por qué una captura tardó.
- `device`, `network` (`wifi`/`celular`), `startedAt`, `operationId`, `sdkVersion`.
- `message`: detalle técnico cuando no se aprueba.
- `toLogJson()`: todo lo anterior en una línea JSON, sin la imagen ni el token.

## API del servidor

La librería habla con un servidor tipo **face_id** de NebuIA en la URL que se configure. Todas las llamadas son `POST`; las de imagen son `multipart/form-data`:

| Llamada | URL por defecto | Campos | Respuesta esperada |
|---|---|---|---|
| Nonce | `{base}/v1/liveness/nonce` | — | `200 {"nonce": "...", "expires_in": 120}` |
| Prueba de vida | `{base}/v1/liveness-batch` | `images` (uno por cuadro, 3 por defecto; el último es el de rostro más grande), `nonce` | `200 {"live": true, "frames": 3, "valid": 3, "votes": {"live": 3, "spoof": 0}}` o `{"live": false, "reason": "spoof"}` |
| Comparación 1:1 | `{base}/v1/faces/verify` | `image`, `id` | `200 {"match": true, "similarity": 0.92, "is_spoof": false}` |

El nonce es de un solo uso y evita que se reenvíe una captura grabada; si hay que reintentar la prueba de vida, la librería pide uno nuevo. Las llamadas de imagen también llevan `operation_id` y `operation_type` (si se dieron) y los `extraFields`. Los errores se esperan como `{"error": "..."}` con 401/403 (token o nonce), 404 (sin registro), 422 (sin rostro o suplantación) o 5xx. La librería también entiende la prueba de vida de un solo cuadro (`/v1/spoofing`, `{"is_spoof": false}`).

Si el servidor del banco usa otras rutas o nombres de campo, se arma la configuración a mano:

```kotlin
val config = FaceVerifyConfig(
    livenessUrl = "https://api.banco.com/biometria/v2/vida",
    verifyUrl = "https://api.banco.com/biometria/v2/verificar",
    nonceUrl = "https://api.banco.com/biometria/v2/nonce",   // null si no se usa
    headers = mapOf("Authorization" to "Bearer $token", "X-Canal" to "app"),
    livenessImageField = "images",
    livenessFrames = 3,           // 1-8
    imageField = "image",
    customerIdField = "id",
    parallelRequests = true,      // false: primero prueba de vida y, solo si pasa, 1:1
    maxRetries = 2,               // reintenta fallas de red, 429 y 5xx; nunca los demás 4xx
    connectTimeoutMs = 10_000,
    readTimeoutMs = 15_000,
)
```

## Captura en el celular

No hay indicaciones para el cliente. La librería revisa cada cuadro de la cámara y solo usa los que cumplen estas reglas:

| Regla | Valor por defecto | Relajada (después de 4 s) |
|---|---|---|
| Hay un rostro con confianza suficiente | ≥ 0.8 (`minFaceConfidence`) | ≥ 0.7 |
| Ancho del rostro respecto a la imagen | 22% a 85% (`minFaceWidthRatio`, `maxFaceWidthRatio`) | desde 13% |
| El rostro no está cortado por el borde | siempre | siempre |
| Centro del rostro cerca del centro | a menos de 25% (`maxCenterOffset`) | a menos de 40% |
| Brillo del rostro (0-255) | 55 a 220 (`minBrightness`, `maxBrightness`) | 35 a 240 |
| Nitidez | ≥ 15 (`minSharpness`) | ≥ 7.5 |

1. Tras 0.5 s de ajuste de la cámara (`warmupMs`), cada cuadro que cumple entra a la ráfaga, como máximo uno cada 150 ms (`minFrameSpacingMs`).
2. Cada cuadro se califica por nitidez, centrado, tamaño del rostro y confianza del detector.
3. La ráfaga dura 1.2 s desde el primer cuadro bueno (`captureWindowMs`). Entonces se envían los 3 mejores a la prueba de vida y el mejor de todos a la 1:1.
4. Si en 5 s no se juntan 3 cuadros (`maxCaptureWindowMs`), se envían los que haya. Si en 4 s no hay suficientes, las reglas se relajan solas (`relaxAfterMs`). Si en 20 s no hubo ninguno, el resultado es `CAPTURE_TIMEOUT`.
5. Si el rostro está oscuro, la pantalla sube su brillo al máximo para iluminarlo.

Cada cuadro se reduce a 800 px por el lado mayor, en JPEG con calidad 80 (35 a 40 KB). Con 3 cuadros más la foto de la 1:1 se envían entre 137 y 163 KB por verificación (medido en un POCO F8 Ultra). La calidad se mantiene así a propósito: la prueba de vida necesita detalle (moiré, bordes de pantalla, textura) para detectar suplantaciones, así que no conviene bajar `maxImageSide` ni `jpegQuality` para ahorrar datos. Los umbrales se ajustan con `FaceVerifyConfig(quality = QualityThresholds(...))` según las pruebas de campo.

## Personalizar textos y colores

Para reemplazar un texto o un color, la app define un recurso con el mismo nombre en su `strings.xml` o `colors.xml`:

| Recurso | Valor por defecto |
|---|---|
| `nebuia_fv_title` | Procesando tu operación |
| `nebuia_fv_subtitle` | Esto toma unos segundos |
| `nebuia_fv_success` | Listo |
| `nebuia_fv_cancel` | Cancelar |
| `nebuia_fv_privacy` | Usamos tu imagen solo para esta verificación. No se guarda en tu teléfono. (Solo con `showPrivacyNotice = true`.) |
| `nebuia_fv_background`, `nebuia_fv_text`, `nebuia_fv_text_secondary`, `nebuia_fv_primary`, `nebuia_fv_icon_background`, `nebuia_fv_success` | Colores (también hay versión para modo oscuro) |

Los textos son neutros a propósito: si se cambian, conviene que tampoco mencionen el rostro ni la identidad, para que se vea igual que cualquier pantalla de "procesando" de la app.

El ícono de éxito se reemplaza igual: `nebuia_fv_ic_success`.

## Privacidad

- Los cuadros viven solo en memoria (como JPEG): no se escriben en disco ni en logs, y se liberan al terminar.
- La cámara se apaga en cuanto se eligen los cuadros.
- `FaceVerifyConfig.toString()` oculta los valores de los encabezados, así que el token no aparece en logs.
- En producción las URLs deben ser `https`. La librería no permite tráfico sin cifrar; eso lo decide la app con su `networkSecurityConfig`.

## App demo

`app/` simula una transferencia de punta a punta. Para probarla:

1. Levantar un face_id con al menos un rostro registrado (`POST /v1/faces` con `id` e `image`).
2. Instalar la demo: `./gradlew :app:installRelease`.
3. En la sección "Servidor (solo pruebas)", capturar la URL de face_id, una llave de API de pruebas y el id del cliente registrado.
4. Tocar **Transferir**.

La demo crea la sesión con la llave de pruebas (en producción eso lo hace el backend). Muestra cada resultado con su detalle y guarda una bitácora de los intentos, con porcentaje de aprobación y tiempos promedio. El botón "Copiar bitácora" copia los intentos como líneas JSON para el informe de pruebas de campo. La demo permite `http` para probar contra un servidor local; la librería no lo cambia.

## Desarrollo

```bash
./gradlew :faceverify:testDebugUnitTest   # pruebas: respuestas, reglas de captura, ráfaga, llamadas HTTP
./gradlew :faceverify:assembleRelease     # AAR
./gradlew :app:assembleRelease            # APK de la demo
./gradlew :faceverify:publishReleasePublicationToEntregaRepository   # repositorio Maven en faceverify/build/repo-entrega
python3 docs/guia/generar_guia.py         # guía de integración en PDF (requiere reportlab)
```

**Publicar una versión:** subir `version` en `faceverify/build.gradle`, actualizar `VERSION` y `FECHA` en `docs/guia/generar_guia.py`, generar los artefactos de arriba, etiquetar (`git tag <versión>`) y crear el Release de GitHub con el zip del repositorio Maven, el AAR y el APK de la demo.

Se necesita JDK 17 y el NDK 27.0.12077973 (lo instala Android Studio desde el SDK Manager).

| Ruta | Qué hay |
|---|---|
| `faceverify/src/main/java/com/distbit/faceverify/` | API pública: `FaceVerifyContract`, `FaceVerifyConfig`, `FaceVerifyRequest`, `FaceVerifyResult` |
| `faceverify/src/main/java/com/distbit/faceverify/internal/` | Pantalla, análisis de cuadros, reglas de captura, ráfaga (`FramePool`), llamadas HTTP e interpretación de respuestas |
| `faceverify/src/main/cpp/` | Detector de rostro (RFB-320 sobre ncnn 20230816, precompilado) |
| `faceverify/src/main/assets/nebuia_fv_face.*` | Modelo del detector (el mismo `det1` de `nebuia_native_android`) |
| `app/` | App demo |
| `docs/` | Guía de integración y registro de rostros para el banco (PDF), y su generador (`docs/guia/generar_guia.py`) |
