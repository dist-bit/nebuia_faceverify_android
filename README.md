# NebuIA FaceVerify · Android

Verificación facial para confirmar que quien autoriza una operación (una transferencia, el alta de un beneficiario, un cambio de datos) es el titular de la cuenta.

El cliente solo ve un aviso breve, **"Estamos confirmando que eres tú"**. No ve la cámara, no hay óvalo y no tiene que hacer gestos. La librería toma una foto con la cámara frontal, revisa en el celular que tenga buena calidad y la envía a dos URLs del servidor:

1. **Prueba de vida**: ¿es una persona real o una foto, pantalla, video o máscara?
2. **Comparación 1:1**: ¿es la misma persona cuyo rostro está registrado?

La app recibe un resultado y decide qué hacer: continuar, pedir un reintento o pedir una validación adicional.

```
App del banco ──► FaceVerify ──► cámara frontal (sin vista) ──► control de calidad en el celular
                                                                      │
                                    ┌──────── POST prueba de vida ◄───┤ (en paralelo)
                                    └──────── POST comparación 1:1 ◄──┘
                                                     │
App del banco ◄── FaceVerifyResult (estado, similitud, tiempos, equipo, red)
```

## Requisitos

- Android 7.0 (API 24) o superior, con cámara frontal.
- Procesadores ARM (`arm64-v8a`, `armeabi-v7a`); en la práctica, cualquier celular. Los emuladores x86 no están soportados.
- La app debe usar `ComponentActivity` (o `AppCompatActivity`/`FragmentActivity`) para registrar el contrato del resultado.
- Tamaño que agrega: unos 4 MB por arquitectura (detector de rostro ncnn + modelo de 1 MB).

## Instalación

**Opción A: JitPack** (el repositorio es privado: requiere una cuenta de JitPack con acceso y su token en `gradle.properties`).

```groovy
// settings.gradle
dependencyResolutionManagement {
    repositories {
        maven {
            url "https://jitpack.io"
            credentials { username = authToken }   // authToken=<token de JitPack> en gradle.properties
        }
    }
}

// app/build.gradle
dependencies {
    implementation 'com.github.dist-bit:nebuia_faceverify_android:0.1.0'
}
```

**Opción B: AAR.** Compilar con `./gradlew :faceverify:assembleRelease` y copiar `faceverify/build/outputs/aar/faceverify-release.aar` a `app/libs/`. Como el AAR no incluye sus dependencias, se agregan a mano:

```groovy
dependencies {
    implementation files('libs/faceverify-release.aar')
    implementation 'androidx.core:core-ktx:1.13.1'
    implementation 'androidx.activity:activity-ktx:1.9.1'
    implementation 'androidx.lifecycle:lifecycle-runtime-ktx:2.8.4'
    implementation 'androidx.camera:camera-core:1.3.4'
    implementation 'androidx.camera:camera-camera2:1.3.4'
    implementation 'androidx.camera:camera-lifecycle:1.3.4'
    implementation 'com.squareup.okhttp3:okhttp:4.12.0'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1'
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
| `REJECTED_SPOOF` | La prueba de vida detectó una suplantación. | No continuar; pedir validación adicional. |
| `REJECTED_MISMATCH` | Persona real, pero no es el titular. | No continuar; pedir validación adicional. |
| `NOT_ENROLLED` | El cliente no tiene rostro registrado (404). | Pedir otro factor o enrolar. |
| `NO_FACE` | El servidor no encontró rostro en la foto (422). | Reintentar. |
| `CAPTURE_TIMEOUT` | No se logró una foto con buena calidad a tiempo. | Reintentar. |
| `CANCELLED` | El cliente canceló. | Regresar a la operación. |
| `CAMERA_PERMISSION_DENIED` | No dio permiso de cámara. | Explicar por qué se necesita. |
| `CAMERA_ERROR` | Sin cámara frontal o no se pudo abrir. | Pedir otro factor. |
| `NETWORK_ERROR` | Sin respuesta después de los reintentos. | Reintentar. |
| `AUTH_ERROR` | Token inválido o vencido (401/403). | Pedir un token nuevo al backend. |
| `SERVER_ERROR` | 5xx, 400 o respuesta con formato desconocido. | Reintentar o pedir otro factor. |

Si la prueba de vida detecta suplantación, el resultado es `REJECTED_SPOOF` aunque la comparación 1:1 coincida.

`FaceVerifyResult` también trae, para la bitácora y el informe del POC:

- `liveness`: `isSpoof`, `detail`, código HTTP, intentos, duración y la respuesta completa.
- `match`: `match`, `similarity`, `isSpoof`, código HTTP, intentos, duración y la respuesta completa.
- `timings`: captura, red y total, en milisegundos.
- `imageBytes`: tamaño de la foto. Viaja una vez en cada llamada.
- `device`, `network` (`wifi`/`celular`), `startedAt`, `operationId`, `sdkVersion`.
- `message`: detalle técnico cuando no se aprueba.
- `toLogJson()`: todo lo anterior en una línea JSON, sin la imagen ni el token.

## API del servidor

La librería habla con un servidor tipo **face_id** de NebuIA en la URL que se configure. Las dos llamadas son `POST multipart/form-data`:

| Llamada | URL por defecto | Campos | Respuesta esperada |
|---|---|---|---|
| Prueba de vida | `{base}/v1/spoofing` | `image` | `200 {"is_spoof": false, "detail": "LIVE ..."}` |
| Comparación 1:1 | `{base}/v1/faces/verify` | `image`, `id` | `200 {"match": true, "similarity": 0.92, "is_spoof": false, "spoof_detail": "..."}` |

Las dos llamadas también llevan `operation_id` y `operation_type` (si se dieron) y los `extraFields` de la configuración. Los errores se esperan como `{"error": "..."}` con 401/403 (token), 404 (sin registro), 422 (sin rostro o suplantación) o 5xx.

Si el servidor del banco usa otras rutas o nombres de campo, se arma la configuración a mano:

```kotlin
val config = FaceVerifyConfig(
    livenessUrl = "https://api.banco.com/biometria/v2/vida?scope=full",
    verifyUrl = "https://api.banco.com/biometria/v2/verificar",
    headers = mapOf("Authorization" to "Bearer $token", "X-Canal" to "app"),
    imageField = "image",
    customerIdField = "id",
    parallelRequests = true,      // false: primero prueba de vida y, solo si pasa, 1:1
    maxRetries = 2,               // reintenta fallas de red, 429 y 5xx; nunca los demás 4xx
    connectTimeoutMs = 10_000,
    readTimeoutMs = 15_000,
)
```

## Control de calidad en el celular

Antes de enviar, la librería revisa cada cuadro de la cámara:

| Regla | Valor por defecto | Indicación al cliente |
|---|---|---|
| Hay un rostro con confianza ≥ 0.8 | `minFaceConfidence` | "Mira de frente a tu pantalla" |
| Ancho del rostro entre 22% y 85% de la imagen | `minFaceWidthRatio`, `maxFaceWidthRatio` | "Acerca / Aleja un poco el teléfono" |
| Centro del rostro a menos de 25% del centro | `maxCenterOffset` | "Pon el teléfono frente a tu rostro" |
| Brillo del rostro entre 55 y 220 (de 255) | `minBrightness`, `maxBrightness` | "Busca un lugar con más luz" / "Evita la luz directa en tu rostro" |
| Nitidez ≥ 15 | `minSharpness` | "Mantén el teléfono quieto" |

La foto se toma cuando 3 cuadros seguidos pasan todas las reglas (`stableFrames`), y se envía el más nítido. Las indicaciones aparecen solo si después de 2.5 s todavía no hay foto (`hintAfterMs`). Si el rostro está oscuro, la pantalla sube su brillo al máximo para iluminarlo. Si en 20 s no hay foto (`captureTimeoutMs`), el resultado es `CAPTURE_TIMEOUT`.

La foto se reduce a 800 px por el lado mayor, en JPEG con calidad 80 (unos 50 a 70 KB). Los umbrales son conservadores y se ajustan con `FaceVerifyConfig(quality = QualityThresholds(...))` según las pruebas de campo.

## Personalizar textos y colores

Para reemplazar un texto o un color, la app define un recurso con el mismo nombre en su `strings.xml` o `colors.xml`:

| Recurso | Valor por defecto |
|---|---|
| `nebuia_fv_title` | Estamos confirmando que eres tú |
| `nebuia_fv_subtitle_capture` | Mira tu pantalla un momento |
| `nebuia_fv_subtitle_verifying` | Verificando… |
| `nebuia_fv_success` | Listo, eres tú |
| `nebuia_fv_privacy` | Usamos tu imagen solo para esta verificación. No se guarda en tu teléfono. |
| `nebuia_fv_cancel` | Cancelar |
| `nebuia_fv_hint_*` | Indicaciones de la tabla anterior |
| `nebuia_fv_background`, `nebuia_fv_text`, `nebuia_fv_text_secondary`, `nebuia_fv_primary`, `nebuia_fv_icon_background`, `nebuia_fv_success` | Colores (también hay versión para modo oscuro) |

Los íconos se reemplazan igual: `nebuia_fv_ic_shield` (mientras verifica) y `nebuia_fv_ic_success`.

## Privacidad

- La foto vive solo en memoria: no se escribe en disco ni en logs, y se libera al terminar.
- La cámara se apaga en cuanto se toma la foto.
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
./gradlew :faceverify:testDebugUnitTest   # pruebas: respuestas, control de calidad, llamadas HTTP
./gradlew :faceverify:assembleRelease     # AAR
./gradlew :app:assembleRelease            # APK de la demo
```

Se necesita JDK 17 y el NDK 27.0.12077973 (lo instala Android Studio desde el SDK Manager).

| Ruta | Qué hay |
|---|---|
| `faceverify/src/main/java/com/distbit/faceverify/` | API pública: `FaceVerifyContract`, `FaceVerifyConfig`, `FaceVerifyRequest`, `FaceVerifyResult` |
| `faceverify/src/main/java/com/distbit/faceverify/internal/` | Pantalla, análisis de cuadros, control de calidad, llamadas HTTP e interpretación de respuestas |
| `faceverify/src/main/cpp/` | Detector de rostro (RFB-320 sobre ncnn 20230816, precompilado) |
| `faceverify/src/main/assets/nebuia_fv_face.*` | Modelo del detector (el mismo `det1` de `nebuia_native_android`) |
| `app/` | App demo |
