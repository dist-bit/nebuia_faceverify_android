"""Genera la Guía de integración (E6) con el mismo formato de la Propuesta POC de Bancrea.

Uso:  python3 docs/guia/generar_guia.py [carpeta de salida]
Genera la guía completa y, aparte, el documento de registro de rostros.
Requiere reportlab. Usa Helvetica (como la propuesta), así que el texto debe ser WinAnsi:
nada de flechas, "mayor o igual" ni emojis.
"""

import os
import sys

from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER
from reportlab.lib.pagesizes import letter
from reportlab.lib.styles import ParagraphStyle
from reportlab.platypus import (
    BaseDocTemplate,
    CondPageBreak,
    Flowable,
    Frame,
    KeepTogether,
    NextPageTemplate,
    PageBreak,
    PageTemplate,
    Paragraph,
    Preformatted,
    Spacer,
    Table,
    TableStyle,
)

AQUI = os.path.dirname(os.path.abspath(__file__))
LOGO = os.path.join(AQUI, "logo-bancrea.png")
LOGO_RATIO = 787 / 225

VERSION = "0.1.0"
FECHA = "2 de diciembre de 2026"
PRE_URL = "https://biometricopre.bancrea.com"

# Lo que cambia entre documentos: portada, encabezado y metadatos.
DOC = {}
GUIA = {
    "archivo": "Guia-Integracion-FaceVerify-Android.pdf",
    "titulo": "Guía de integración · Verificación biométrica en Android",
    "encabezado": "Guía de integración · Verificación biométrica en Android",
    "etiqueta": "ENTREGABLE E6 · GUÍA DE INTEGRACIÓN",
    "lineas": ("Verificación biométrica", "en la app Android"),
    "subtitulo": "Cómo agregar el módulo NebuIA FaceVerify a la app de Bancrea para confirmar, sin que el "
                 "cliente lo note, que quien autoriza una operación es realmente el titular de la cuenta.",
}
REGISTRO = {
    "archivo": "Registro-Rostros-FaceVerify.pdf",
    "titulo": "Registro de rostros de prueba · Verificación biométrica",
    "encabezado": "Registro de rostros de prueba · Verificación biométrica",
    "etiqueta": "ENTREGABLE E6 · COMPLEMENTO DE LA GUÍA",
    "lineas": ("Registro de rostros", "y enlace con la app"),
    "subtitulo": "Cómo registrar los rostros de los usuarios de prueba en el servicio biométrico de Bancrea "
                 "y cómo la app los enlaza al verificar una operación.",
}

# ── Colores y medidas de la propuesta ──────────────────────────────────────────
BLUE = colors.HexColor("#03539B")
LIGHT = colors.HexColor("#25A4DD")
GREEN = colors.HexColor("#76B642")
GRAY = colors.HexColor("#585F65")
TEXT = colors.HexColor("#2E3438")
PANEL = colors.HexColor("#F2F7FB")
RULE = colors.HexColor("#D9E3EC")
NAVY = colors.HexColor("#062F57")
MID = colors.HexColor("#0C69AD")
CALLOUT_BG = colors.HexColor("#F1F8EA")
ON_DARK = colors.HexColor("#EAF3FA")

W, H = letter
M = 56.7
CONTENT_W = W - 2 * M

# ── Estilos ────────────────────────────────────────────────────────────────────
S = {
    "label": ParagraphStyle("label", fontName="Helvetica-Bold", fontSize=8, leading=10, textColor=LIGHT, spaceAfter=5),
    "h1": ParagraphStyle("h1", fontName="Helvetica", fontSize=21, leading=25, textColor=BLUE, spaceAfter=9),
    "lead": ParagraphStyle("lead", fontName="Helvetica", fontSize=11, leading=16, textColor=GRAY, spaceAfter=14),
    "h3": ParagraphStyle("h3", fontName="Helvetica-Bold", fontSize=11, leading=14, textColor=BLUE, spaceBefore=10, spaceAfter=5),
    "body": ParagraphStyle("body", fontName="Helvetica", fontSize=10, leading=14.5, textColor=TEXT, spaceAfter=6),
    "bullet": ParagraphStyle("bullet", fontName="Helvetica", fontSize=10, leading=14.5, textColor=TEXT,
                             leftIndent=12, bulletIndent=0, spaceAfter=4),
    "cell": ParagraphStyle("cell", fontName="Helvetica", fontSize=9, leading=12, textColor=TEXT),
    "cell_first": ParagraphStyle("cell_first", fontName="Helvetica-Bold", fontSize=9, leading=12, textColor=BLUE),
    "cell_head": ParagraphStyle("cell_head", fontName="Helvetica-Bold", fontSize=9, leading=12, textColor=colors.white),
    "cell_mono": ParagraphStyle("cell_mono", fontName="Courier", fontSize=8.3, leading=11, textColor=TEXT),
    "callout": ParagraphStyle("callout", fontName="Helvetica", fontSize=10, leading=14.5, textColor=BLUE),
    "code": ParagraphStyle("code", fontName="Courier", fontSize=8.2, leading=10.6, textColor=TEXT),
    "stat_num": ParagraphStyle("stat_num", fontName="Helvetica", fontSize=24, leading=28, textColor=BLUE, alignment=TA_CENTER),
    "stat_cap": ParagraphStyle("stat_cap", fontName="Helvetica", fontSize=8.5, leading=11, textColor=GRAY, alignment=TA_CENTER),
    "step_num": ParagraphStyle("step_num", fontName="Helvetica", fontSize=22, leading=26, textColor=GREEN),
    "step_title": ParagraphStyle("step_title", fontName="Helvetica-Bold", fontSize=9.5, leading=12, textColor=BLUE, spaceAfter=3),
    "step_text": ParagraphStyle("step_text", fontName="Helvetica", fontSize=8.8, leading=12, textColor=TEXT),
}


# ── Página ─────────────────────────────────────────────────────────────────────
def draw_cover(c, doc):
    c.saveState()
    c.setFillColor(colors.white)
    c.rect(0, 0, W, H, stroke=0, fill=1)
    for x0, x1, col in ((0, 275.4, BLUE), (275.4, 459.0, LIGHT), (459.0, W, GREEN)):
        c.setFillColor(col)
        c.rect(x0, H - 8, x1 - x0, 8, stroke=0, fill=1)
    c.drawImage(LOGO, 57, H - 130, width=170, height=170 / LOGO_RATIO, mask="auto")

    c.setFillColor(GREEN)
    c.rect(56.7, H - 267.9, 45.3, 3, stroke=0, fill=1)
    c.setFillColor(LIGHT)
    c.setFont("Helvetica-Bold", 9)
    c.drawString(57, H - 287, DOC["etiqueta"])
    c.setFillColor(BLUE)
    c.setFont("Helvetica", 30)
    c.drawString(57, H - 318, DOC["lineas"][0])
    c.drawString(57, H - 354, DOC["lineas"][1])

    sub = Paragraph(
        DOC["subtitulo"],
        ParagraphStyle("sub", fontName="Helvetica", fontSize=11.5, leading=16.5, textColor=GRAY),
    )
    _, h = sub.wrap(440, 200)
    sub.drawOn(c, 57, H - 385 - h)

    c.setFillColor(PANEL)
    c.rect(0, 0, W, H - 528.4, stroke=0, fill=1)
    c.setStrokeColor(RULE)
    c.setLineWidth(0.6)
    c.line(0, H - 528.4, W, H - 528.4)

    fields = [
        (57, 577, "PREPARADO PARA", "Banco Bancrea, S.A.", "Equipo de desarrollo móvil"),
        (314, 577, "FECHA", FECHA, f"Versión de la librería: {VERSION}"),
        (57, 642, "PREPARADO POR", "NebuIA", "Equipo de Identidad Digital"),
        (314, 642, "REFERENCIA", "Propuesta POC de biometría", "Entregables E2, E5 y E6"),
    ]
    for x, y, label, value, extra in fields:
        c.setFillColor(LIGHT)
        c.setFont("Helvetica-Bold", 7.5)
        c.drawString(x, H - y - 6, label)
        c.setFillColor(BLUE)
        c.setFont("Helvetica-Bold", 9.5)
        c.drawString(x, H - y - 19, value)
        c.setFillColor(GRAY)
        c.setFont("Helvetica", 9.5)
        c.drawString(x, H - y - 32, extra)

    c.setFont("Helvetica", 7.5)
    c.drawString(57, H - 750, "Documento confidencial · Uso exclusivo de Banco Bancrea")
    c.restoreState()


def draw_inner(c, doc):
    c.saveState()
    c.setFillColor(BLUE)
    c.rect(0, H - 4, 367.2, 4, stroke=0, fill=1)
    c.setFillColor(GREEN)
    c.rect(367.2, H - 4, W - 367.2, 4, stroke=0, fill=1)
    c.drawImage(LOGO, 57, H - 50, width=85, height=85 / LOGO_RATIO, mask="auto")
    c.setFillColor(GRAY)
    c.setFont("Helvetica", 8)
    c.drawRightString(W - M, H - 37, DOC["encabezado"])
    c.setStrokeColor(RULE)
    c.setLineWidth(0.6)
    c.line(M, H - 58.1, W - M, H - 58.1)
    c.line(M, H - 748.1, W - M, H - 748.1)
    c.setFont("Helvetica", 7.5)
    c.drawString(M, H - 761, "NebuIA · Identidad digital")
    c.drawCentredString(W / 2, H - 761, "Confidencial — Banco Bancrea")
    c.drawRightString(W - M, H - 761, f"Pág. {doc.page}")
    c.restoreState()


# ── Bloques ────────────────────────────────────────────────────────────────────
def P(text, style="body"):
    return Paragraph(text, S[style])


def section(label, title, lead=None):
    out = [P(label.upper(), "label"), P(title, "h1")]
    if lead:
        out.append(P(lead, "lead"))
    return out


def bullets(items):
    return [Paragraph(t, S["bullet"], bulletText="•") for t in items]


def table(head, rows, widths, mono_cols=()):
    data = [[P(h, "cell_head") for h in head]]
    for row in rows:
        cells = []
        for i, v in enumerate(row):
            style = "cell_first" if i == 0 else ("cell_mono" if i in mono_cols else "cell")
            cells.append(P(v, style))
        data.append(cells)
    t = Table(data, colWidths=[CONTENT_W * w for w in widths], repeatRows=1)
    cmds = [
        ("BACKGROUND", (0, 0), (-1, 0), BLUE),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("TOPPADDING", (0, 0), (-1, -1), 6.5),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 6.5),
        ("LEFTPADDING", (0, 0), (-1, -1), 7),
        ("RIGHTPADDING", (0, 0), (-1, -1), 7),
        ("LINEBELOW", (0, 1), (-1, -1), 0.5, RULE),
    ]
    for r in range(2, len(data), 2):
        cmds.append(("BACKGROUND", (0, r), (-1, r), PANEL))
    t.setStyle(TableStyle(cmds))
    return t


def callout(text):
    t = Table([[P(text, "callout")]], colWidths=[CONTENT_W])
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), CALLOUT_BG),
        ("LINEBEFORE", (0, 0), (0, -1), 4, GREEN),
        ("TOPPADDING", (0, 0), (-1, -1), 11),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 11),
        ("LEFTPADDING", (0, 0), (-1, -1), 16),
        ("RIGHTPADDING", (0, 0), (-1, -1), 14),
    ]))
    return t


def code(text):
    t = Table([[Preformatted(text.strip("\n"), S["code"])]], colWidths=[CONTENT_W])
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), PANEL),
        ("BOX", (0, 0), (-1, -1), 0.5, RULE),
        ("LINEBEFORE", (0, 0), (0, -1), 2, LIGHT),
        ("TOPPADDING", (0, 0), (-1, -1), 8),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 8),
        ("LEFTPADDING", (0, 0), (-1, -1), 11),
    ]))
    return t


def stats(items):
    row = [[P(num, "stat_num"), Spacer(1, 3), P(cap, "stat_cap")] for num, cap in items]
    t = Table([row], colWidths=[CONTENT_W / len(items)] * len(items))
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), PANEL),
        ("LINEBEFORE", (1, 0), (-1, -1), 0.6, RULE),
        ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
        ("TOPPADDING", (0, 0), (-1, -1), 13),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 13),
    ]))
    return t


class GreenHeading(Flowable):
    """Subtítulo azul con la línea verde debajo, como "Cómo lo vive el cliente"."""

    def __init__(self, text):
        super().__init__()
        self.text = text

    def wrap(self, aw, ah):
        return aw, 28

    def draw(self):
        c = self.canv
        c.setFillColor(BLUE)
        c.setFont("Helvetica-Bold", 11)
        c.drawString(0, 12, self.text)
        c.setStrokeColor(GREEN)
        c.setLineWidth(2)
        c.line(0, 2, CONTENT_W, 2)


def steps(items):
    cells = [[P(str(i + 1), "step_num"), P(t, "step_title"), P(d, "step_text")] for i, (t, d) in enumerate(items)]
    t = Table([cells], colWidths=[CONTENT_W / len(items)] * len(items))
    t.setStyle(TableStyle([
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("LEFTPADDING", (0, 0), (-1, -1), 6),
        ("RIGHTPADDING", (0, 0), (-1, -1), 10),
        ("TOPPADDING", (0, 0), (-1, -1), 6),
    ]))
    return t


class Flow(Flowable):
    """Cuatro cajas de color con flechas, como "Cómo funciona por dentro"."""

    def __init__(self, boxes, height=88):
        super().__init__()
        self.boxes = boxes
        self.h = height

    def wrap(self, aw, ah):
        return aw, self.h

    def draw(self):
        c = self.canv
        gap = 21.4
        bw = (CONTENT_W - gap * (len(self.boxes) - 1)) / len(self.boxes)
        fills = [NAVY, BLUE, MID, GREEN]
        for i, (title, text) in enumerate(self.boxes):
            x = i * (bw + gap)
            c.setFillColor(fills[i % len(fills)])
            c.roundRect(x, 0, bw, self.h, 6, stroke=0, fill=1)
            t = Paragraph(title, ParagraphStyle("ft", fontName="Helvetica-Bold", fontSize=9, leading=11.5,
                                                textColor=colors.white, alignment=TA_CENTER))
            d = Paragraph(text, ParagraphStyle("fd", fontName="Helvetica", fontSize=7.8, leading=10,
                                               textColor=ON_DARK, alignment=TA_CENTER))
            _, th = t.wrap(bw - 14, self.h)
            _, dh = d.wrap(bw - 14, self.h)
            top = (self.h + th + dh + 4) / 2
            t.drawOn(c, x + 7, top - th)
            d.drawOn(c, x + 7, top - th - 4 - dh)
            if i < len(self.boxes) - 1:
                ax = x + bw + 3.4
                c.setStrokeColor(GRAY)
                c.setFillColor(GRAY)
                c.setLineWidth(1.4)
                c.line(ax, self.h / 2, ax + 11.6, self.h / 2)
                p = c.beginPath()
                p.moveTo(ax + 9, self.h / 2 + 3.7)
                p.lineTo(ax + 14.6, self.h / 2)
                p.lineTo(ax + 9, self.h / 2 - 3.7)
                p.close()
                c.drawPath(p, stroke=0, fill=1)


# ── Contenido ──────────────────────────────────────────────────────────────────
def seccion_registro():
    f = section(
        "Registro de rostros",
        "Registrar rostros y enlazarlos con la app",
        "Para verificar a un cliente, su rostro debe estar registrado en el servicio biométrico con un "
        "identificador. La app usa ese mismo identificador al lanzar la verificación: así se enlazan.",
    )
    f.append(table(
        ["Ambiente de pruebas (PRE)", "Dirección"],
        [
            ["Servicio biométrico", PRE_URL],
            ["Panel de operación", PRE_URL + "/admin/"],
            ["Estado del servicio", "GET " + PRE_URL + "/v1/health"],
        ],
        [0.34, 0.66],
        mono_cols=(1,),
    ))
    f.append(Spacer(1, 3))
    f.append(P("<font size='8.5' color='#585F65'>Dos nodos internos (PRE-BMF y PRE-BMF2) detrás del balanceador; "
               "los rostros registrados se replican entre ambos. La dirección de producción la define Bancrea.</font>"))

    f.append(P("1. Elegir el identificador", "h3"))
    f += bullets([
        "<b>id</b> (obligatorio): un identificador interno y estable del cliente en el banco, por ejemplo su "
        "número de cliente o un id biométrico propio. Es la llave que une el rostro con el cliente y no debe cambiar.",
        "Conviene que el id no contenga datos personales (nombre, CURP, RFC, teléfono): el servicio guarda solo el "
        "id y el vector biométrico; los datos personales se quedan en los sistemas del banco.",
        "<b>label</b> (opcional): un texto para leer el catálogo, por ejemplo Prueba-01. Si se omite se usa el id. "
        "El servicio rechaza etiquetas con CURP, RFC, NSS o identificadores numéricos largos.",
    ])

    f.append(P("2. Registrar el rostro", "h3"))
    f.append(P("Registrar es una operación privilegiada: requiere la llave de API y se hace desde el panel o desde un "
               "servidor del banco, nunca desde la app."))
    f.append(P("<b>Opción A · Panel de operación.</b> Se entra a <font face='Courier'>/admin/</font> con una llave de "
               "API de administrador y, en el <b>Catálogo</b>:"))
    f += bullets([
        "<b>Enrolar rostro:</b> se captura el ID, la etiqueta (opcional) y la foto (JPG o PNG, un solo rostro, de "
        "frente). La casilla <b>Foto ya capturada (de archivo)</b> se marca solo para fotos de expediente: omite la "
        "prueba de vida, que una foto de una foto reprueba por diseño.",
        "<b>Carga masiva:</b> se suben varias fotos de una vez y el nombre del archivo define el id: "
        "<font face='Courier'>CLI-000123.jpg</font> queda con id CLI-000123, y "
        "<font face='Courier'>CLI-000123__Prueba-01.jpg</font> además le pone la etiqueta Prueba-01. "
        "Se registran como fotos de archivo.",
    ])
    f.append(P("<b>Opción B · API, de servidor a servidor.</b> Con una selfie tomada en vivo:"))
    f.append(code(f"""
curl -X POST {PRE_URL}/v1/faces \\
  -H "X-API-Key: <llave de API, solo en servidor>" \\
  -F "id=CLI-000123" \\
  -F "label=Prueba-01" \\
  -F "image=@selfie.jpg"

200 {{"id": "CLI-000123", "label": "Prueba-01", "liveness_checked": true, "is_spoof": false, ...}}
"""))
    f.append(Spacer(1, 4))
    f += bullets([
        "Para una foto de expediente se agrega <font face='Courier'>-F \"skip_liveness=true\"</font>: el banco "
        "responde por la procedencia de la imagen.",
        "Errores: 422 si no hay rostro o se detecta suplantación, 400 si la etiqueta trae datos personales y "
        "401 si la llave no es válida.",
        "Para varios rostros se repite la llamada desde el servidor del banco; cada registro se replica a los dos nodos.",
    ])
    f.append(callout("<b>Para las pruebas de campo</b>, registren a cada usuario de prueba con una selfie en vivo, de "
                     "frente y con buena luz, tomada con un celular. Es la condición más parecida a la verificación "
                     "y da comparaciones más confiables que una foto de expediente."))

    f.append(P("3. Enlazarlo desde la app", "h3"))
    f.append(P("La app nunca registra rostros ni guarda la llave. Cuando el cliente va a confirmar una operación, el "
               "backend del banco ya sabe quién es porque inició sesión: busca su id biométrico, crea el token de "
               "sesión y le regresa ambos a la app."))
    f.append(code(f"""
// Backend del banco: autentica al cliente y crea la sesión
//   POST {PRE_URL}/v1/session   (X-API-Key)
//   -> {{"session_token": "...", "ttl_seconds": 900}}
// Respuesta a la app: {{"token": "...", "customerId": "CLI-000123"}}

val sesion = backend.sesionBiometrica()
val config = FaceVerifyConfig.forFaceId("{PRE_URL}", sesion.token)
verificacion.launch(
    FaceVerifyRequest(
        customerId = sesion.customerId,      // el mismo id con el que se registró el rostro
        config = config,
        operationId = folio,
        operationType = "transferencia",
    )
)
"""))
    f.append(Spacer(1, 4))
    f += bullets([
        "El servicio compara el rostro capturado contra el registrado con ese id. Si el id no existe, el "
        "resultado es <b>NOT_ENROLLED</b>.",
        "El id lo entrega el backend, no lo elige la app: así una app modificada no puede verificarse contra el "
        "rostro de otra persona. Para producción, conviene además que el backend confirme el resultado con el "
        "servicio antes de ejecutar la operación, en lugar de confiar solo en lo que reporta la app.",
        "En el panel, el Catálogo muestra los ids registrados y el tablero, cada verificación con su resultado.",
    ])
    f.append(callout("<b>Antes de probar desde celulares</b>, confirmar que " + PRE_URL + " responde desde la red "
                     "celular o Wi-Fi de los teléfonos de prueba (GET /v1/health), y que el balanceador y el WAF "
                     "permiten los POST multipart a /v1/liveness/nonce, /v1/liveness-batch y /v1/faces/verify. "
                     "Hasta ahora el servicio se ha usado con el widget web."))
    return f


def contenido_registro():
    return [NextPageTemplate("inner"), PageBreak()] + seccion_registro()


def contenido():
    f = [NextPageTemplate("inner"), PageBreak()]

    # 1. Visión general
    f += section(
        "Visión general",
        "Qué hace el módulo",
        "NebuIA FaceVerify es una librería para la app Android de Bancrea. Cuando el cliente confirma una "
        "operación sensible, toma su rostro con la cámara frontal sin que lo note, lo envía a la API de prueba "
        "de vida y reconocimiento 1:1, y le regresa a la app un resultado para decidir si la operación continúa.",
    )
    f.append(stats([
        ("3.2 s", "verificación de punta a punta, medida en campo"),
        ("0", "indicaciones o gestos para el cliente"),
        ("3", "cuadros votados en la prueba de vida"),
        ("1", "llamada para lanzarla desde la app"),
    ]))
    f.append(Spacer(1, 12))
    f.append(GreenHeading("Cómo lo vive el cliente"))
    f.append(steps([
        ("Confirma su operación", "Autoriza una transferencia, un alta de beneficiario o un cambio de datos, como siempre."),
        ("Ve una pantalla de proceso", "\"Procesando tu operación\". No hay cámara visible, óvalo ni instrucciones."),
        ("Verificación en segundo plano", "La cámara frontal toma varios cuadros, elige los mejores y los envía cifrados a la API."),
        ("Sigue su camino", "Si se aprueba, la operación continúa. Si no, la app decide: reintento o validación adicional."),
    ]))
    f.append(Spacer(1, 9))
    f.append(P("Cómo funciona por dentro", "h3"))
    f.append(Spacer(1, 4))
    f.append(Flow([
        ("App de Bancrea", "Una operación sensible lanza la verificación"),
        ("Módulo NebuIA", "Ráfaga de cuadros, control de calidad y selección en el celular"),
        ("API biométrica", "Nonce, prueba de vida con 3 cuadros y comparación 1:1"),
        ("Decisión", "La app recibe el resultado y lo registra en su bitácora"),
    ]))
    f.append(Spacer(1, 9))
    f.append(P("Qué se entrega", "h3"))
    f.append(table(
        ["Archivo", "Qué es"],
        [
            ["nebuia-faceverify-android-0.1.0-maven.zip",
             "Repositorio Maven con la librería y la lista de sus dependencias. Es la forma recomendada de instalarla."],
            ["nebuia_faceverify_android-0.1.0.aar", "La librería sola, para instalarla a mano."],
            ["FaceVerify-demo-0.1.0.apk", "App demostrativa que simula una transferencia de punta a punta."],
            ["Registro-Rostros-FaceVerify.pdf", "Registro de rostros de prueba, como documento aparte."],
        ],
        [0.42, 0.58],
    ))

    # 2. Requisitos e instalación
    f.append(PageBreak())
    f += section(
        "Instalación",
        "Requisitos e instalación",
        "Se instala como cualquier dependencia de Gradle: NebuIA la entrega como un repositorio Maven en una "
        "carpeta, y Gradle descarga solo sus dependencias públicas.",
    )
    f.append(table(
        ["Aspecto", "Requisito"],
        [
            ["Android", "7.0 (API 24) o superior, con cámara frontal."],
            ["Compilación", "compileSdk 34 o superior, Java 17 y Kotlin."],
            ["Arquitecturas", "arm64-v8a y armeabi-v7a, es decir, todos los celulares actuales. No incluye x86, "
                              "así que no corre en emuladores Intel; los emuladores ARM (Mac con Apple Silicon) sí funcionan."],
            ["Pantalla que la lanza", "ComponentActivity, AppCompatActivity o FragmentActivity, o un Fragment."],
            ["Tamaño", "Unos 4 MB por arquitectura. Con Android App Bundle cada celular descarga solo la suya."],
            ["Permisos", "CAMERA, INTERNET y ACCESS_NETWORK_STATE. Los declara la librería y el de cámara lo pide ella misma."],
        ],
        [0.26, 0.74],
    ))
    f.append(P("Opción A (recomendada): repositorio Maven local", "h3"))
    f.append(P("1. Descomprimir <b>nebuia-faceverify-android-0.1.0-maven.zip</b> dentro del proyecto, por ejemplo en "
               "<font face='Courier'>libs/maven</font>."))
    f.append(P("2. Agregar esa carpeta como repositorio en <font face='Courier'>settings.gradle.kts</font>:"))
    f.append(code("""
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("libs/maven") }
    }
}
"""))
    f.append(Spacer(1, 6))
    f.append(P("3. Agregar la dependencia en <font face='Courier'>app/build.gradle.kts</font>:"))
    f.append(code("""
dependencies {
    implementation("com.github.dist-bit:nebuia_faceverify_android:0.1.0")
}
"""))
    f.append(Spacer(1, 6))
    f.append(P("Para actualizar, NebuIA entrega una carpeta nueva: se reemplaza <font face='Courier'>libs/maven</font> "
               "y se cambia el número de versión."))
    f.append(P("Si se prefiere instalar el AAR a mano, sin el repositorio Maven, ver el anexo al final de esta guía."))

    # Registro de rostros
    f.append(PageBreak())
    f += seccion_registro()

    # 3. Integración
    f.append(PageBreak())
    f += section(
        "Integración",
        "Integración paso a paso",
        "Son tres piezas: el backend de Bancrea crea un token de sesión, la app lanza la verificación al "
        "confirmar la operación y, con el resultado, decide si la operación continúa.",
    )
    f.append(P("1. El backend crea un token de sesión", "h3"))
    f.append(P("La llave de API del servicio biométrico vive solo en el backend del banco. Antes de cada "
               "verificación, el backend pide un token de corta duración (15 minutos) y se lo pasa a la app."))
    f.append(code("""
POST https://biometricopre.bancrea.com/v1/session
X-API-Key: <llave de API, solo en el backend>

200 {"session_token": "...", "ttl_seconds": 900}
"""))
    f.append(P("2. La app registra el contrato", "h3"))
    f.append(P("Se registra una sola vez, como propiedad de la Activity o del Fragment que confirma la operación "
               "(ComponentActivity, AppCompatActivity o Fragment):"))
    f.append(code("""
private val verificacion = registerForActivityResult(FaceVerifyContract()) { resultado ->
    bitacora.registrar(resultado.toLogJson())
    when (resultado.status) {
        FaceVerifyStatus.APPROVED -> ejecutarTransferencia()
        FaceVerifyStatus.CANCELLED -> Unit
        FaceVerifyStatus.NO_FACE, FaceVerifyStatus.INCONCLUSIVE,
        FaceVerifyStatus.CAPTURE_TIMEOUT, FaceVerifyStatus.NETWORK_ERROR -> ofrecerReintento()
        else -> pedirValidacionAdicional()
    }
}
"""))
    f.append(P("3. La app lanza la verificación al confirmar", "h3"))
    f.append(code("""
private fun alConfirmar(folio: String) = lifecycleScope.launch {
    val token = backend.crearSesionBiometrica()                          // paso 1
    val config = FaceVerifyConfig.forFaceId("https://biometricopre.bancrea.com", token)
    verificacion.launch(
        FaceVerifyRequest(
            customerId = cliente.idBiometrico,           // ver "Registro de rostros"
            config = config,
            operationId = folio,
            operationType = "transferencia",
        )
    )
}
"""))
    f.append(Spacer(1, 8))
    f.append(P("La pantalla de la librería se abre encima de la app, toma los cuadros, consulta la API y se cierra "
               "sola; todo toma unos 3 segundos. Imports: <font face='Courier'>com.distbit.faceverify.*</font>."))
    f.append(Spacer(1, 6))
    f.append(callout("<b>La app no guarda la imagen ni el token.</b> La librería no escribe nada en el teléfono, "
                     "no regresa imágenes a la app y el token vence en 15 minutos."))

    # 4. Resultados
    f.append(PageBreak())
    f += section(
        "Resultados",
        "Qué hacer con cada resultado",
        "La librería no decide por Bancrea: regresa un estado y los datos de la verificación, y la app aplica "
        "sus propias reglas de negocio.",
    )
    f.append(table(
        ["Estado", "Qué pasó", "Acción sugerida"],
        [
            ["APPROVED", "Persona real y es el titular.", "Continuar la operación."],
            ["REJECTED_SPOOF", "Foto, pantalla, video o máscara (mayoría de los cuadros), o cuadros de "
                               "personas distintas.", "Validación adicional."],
            ["REJECTED_MISMATCH", "Persona real, pero no es el titular.", "Validación adicional."],
            ["NOT_ENROLLED", "El cliente no tiene rostro registrado.", "Otro factor, o enrolar."],
            ["NO_FACE", "El servidor no encontró rostro en las fotos.", "Ofrecer reintento."],
            ["INCONCLUSIVE", "La votación de prueba de vida empató.", "Ofrecer reintento."],
            ["CAPTURE_TIMEOUT", "No hubo un rostro utilizable en 20 segundos.", "Ofrecer reintento."],
            ["NETWORK_ERROR", "Sin respuesta después de los reintentos.", "Ofrecer reintento."],
            ["AUTH_ERROR", "Token vencido o inválido, o nonce rechazado.", "Pedir un token nuevo."],
            ["SERVER_ERROR", "Error del servidor o respuesta desconocida.", "Reintento u otro factor."],
            ["CANCELLED", "El cliente canceló.", "Regresar a la operación."],
            ["CAMERA_PERMISSION_DENIED", "El cliente no dio permiso de cámara.", "Explicar para qué se usa."],
            ["CAMERA_ERROR", "Sin cámara frontal o no se pudo abrir.", "Otro factor."],
        ],
        [0.31, 0.43, 0.26],
    ))
    f.append(Spacer(1, 4))
    f.append(P("Si la prueba de vida detecta suplantación, el resultado es REJECTED_SPOOF aunque la comparación "
               "1:1 haya coincidido."))
    f.append(P("Datos para la bitácora", "h3"))
    f.append(callout("<b>resultado.toLogJson()</b> entrega en una línea JSON, sin imágenes ni tokens: estado, folio y "
                     "tipo de operación; veredicto, motivo y votos de la prueba de vida; coincidencia y similitud de la "
                     "1:1; tiempos de captura, red y total; bytes enviados; cuadros descartados por motivo; modelo del "
                     "celular, versión de Android y tipo de red."))

    # 5. API
    f.append(PageBreak())
    f += section(
        "Conexión",
        "Conexión con la API biométrica",
        "La librería habla con un servicio tipo face_id de NebuIA en la URL que Bancrea configure. "
        "Son tres llamadas POST por verificación, todas con Authorization: Bearer y el token de sesión.",
    )
    f.append(table(
        ["Llamada", "Ruta", "Envía", "Respuesta"],
        [
            ["Nonce", "/v1/liveness/nonce", "Nada (solo el token).", '{"nonce": "...", "expires_in": 120}'],
            ["Prueba de vida", "/v1/liveness-batch", "3 cuadros en el campo images y el nonce.",
             '{"live": true, "votes": {...}}<br/>{"live": false, "reason": "spoof"}'],
            ["Comparación 1:1", "/v1/faces/verify", "El mejor cuadro en image y el id del cliente.",
             '{"match": true, "similarity": 0.92}'],
        ],
        [0.15, 0.21, 0.24, 0.40],
        mono_cols=(1, 3),
    ))
    f.append(Spacer(1, 6))
    f += bullets([
        "La prueba de vida y la 1:1 salen en paralelo. El nonce es de un solo uso: evita que se reenvíe una "
        "captura grabada. Si hay que reintentar, la librería pide uno nuevo.",
        "Las fallas de red, 429 y 5xx se reintentan 2 veces con espera creciente; los demás 4xx no. "
        "Tiempos de espera: 10 s para conectar y 15 s para responder.",
        "Las llamadas también llevan operation_id y operation_type, para cruzar la bitácora del servidor con la de la app.",
    ])
    f.append(P("Si la API del banco usa otras rutas o campos", "h3"))
    f.append(code("""
val config = FaceVerifyConfig(
    livenessUrl = "https://<api-del-banco>/biometria/vida",
    verifyUrl = "https://<api-del-banco>/biometria/verificar",
    nonceUrl = "https://<api-del-banco>/biometria/nonce",     // null si no se usa
    headers = mapOf("Authorization" to "Bearer $token"),
    livenessImageField = "images",
    imageField = "image",
    customerIdField = "id",
    parallelRequests = true,     // false: primero prueba de vida y, solo si pasa, la 1:1
)
"""))

    # 6. Captura y seguridad
    f.append(PageBreak())
    f += section(
        "Seguridad",
        "Captura y seguridad",
        "Por seguridad, el cliente no sabe que se analiza su rostro, y quien intenta un fraude tampoco: no recibe "
        "pistas que le ayuden a preparar una suplantación.",
    )
    f.append(P("Cómo se eligen los cuadros", "h3"))
    f.append(table(
        ["Regla", "Normal", "Relajada (después de 4 s)"],
        [
            ["Rostro detectado con confianza", "0.8 o más", "0.7 o más"],
            ["Ancho del rostro en la imagen", "22% a 85%", "desde 13%"],
            ["Rostro completo, sin cortar por el borde", "siempre", "siempre"],
            ["Distancia del centro", "hasta 25%", "hasta 40%"],
            ["Brillo del rostro (0 a 255)", "55 a 220", "35 a 240"],
            ["Nitidez", "15 o más", "7.5 o más"],
        ],
        [0.44, 0.24, 0.32],
    ))
    f.append(Spacer(1, 6))
    f += bullets([
        "Mientras hay un rostro, la librería toma un cuadro cada 150 ms durante 1.2 s y califica cada uno por nitidez, "
        "centrado, tamaño y confianza. Envía los 3 mejores a la prueba de vida y el mejor de todos a la 1:1.",
        "Si el rostro está oscuro, la pantalla sube su brillo para iluminarlo. Si en 20 s no hubo un rostro "
        "utilizable, el resultado es CAPTURE_TIMEOUT.",
        "Cada cuadro se envía a 800 px y calidad JPEG 80, entre 137 y 173 KB por verificación. La calidad se "
        "mantiene alta a propósito: la prueba de vida necesita detalle (moiré, bordes de pantalla, textura) para "
        "detectar suplantaciones.",
    ])
    f.append(P("Controles de seguridad", "h3"))
    f += bullets([
        "<b>Pantalla neutra.</b> Solo \"Procesando tu operación\". Sin cámara visible, óvalo, indicaciones ni menciones al rostro.",
        "<b>Votación con varios cuadros.</b> El servidor decide por mayoría y comprueba que todos sean de la misma persona.",
        "<b>Nonce de un solo uso.</b> Una captura grabada no se puede reenviar.",
        "<b>Llave solo en el backend.</b> La app solo recibe un token que vence en 15 minutos.",
        "<b>Nada en el teléfono.</b> Los cuadros viven en memoria, se envían por HTTPS y la cámara se apaga en cuanto se eligen.",
    ])
    f.append(Spacer(1, 6))
    f.append(callout("<b>Para cumplimiento.</b> Android siempre muestra su indicador de cámara en uso (un punto verde) "
                     "mientras la cámara está encendida; no se puede ocultar. El aviso de privacidad y el consentimiento "
                     "que el cliente acepta al registrar su rostro deben cubrir que la verificación ocurre sin aviso en "
                     "pantalla. Si el área de cumplimiento pide un aviso en cada verificación, se activa con "
                     "showPrivacyNotice = true."))

    # 7. Personalización y pruebas
    f.append(PageBreak())
    f += section(
        "Pruebas",
        "Personalización y pruebas",
        "Los textos y colores se adaptan a la app de Bancrea sin tocar la librería, y la app demostrativa permite "
        "probar la experiencia completa antes de integrarla.",
    )
    f.append(P("Textos y colores", "h3"))
    f.append(P("Se reemplazan definiendo en la app un recurso con el mismo nombre. Conviene que los textos sigan sin "
               "mencionar el rostro ni la identidad."))
    f.append(table(
        ["Recurso", "Valor por defecto"],
        [
            ["nebuia_fv_title", "Procesando tu operación"],
            ["nebuia_fv_subtitle", "Esto toma unos segundos"],
            ["nebuia_fv_success", "Listo"],
            ["nebuia_fv_cancel", "Cancelar"],
            ["nebuia_fv_background, nebuia_fv_text, nebuia_fv_text_secondary, nebuia_fv_primary, nebuia_fv_success",
             "Colores de la pantalla, con versión para modo oscuro."],
        ],
        [0.55, 0.45],
        mono_cols=(),
    ))
    f.append(P("App demostrativa", "h3"))
    f += bullets([
        "Instalar <b>FaceVerify-demo-0.1.0.apk</b> en el celular de prueba.",
        "En \"Servidor (solo pruebas)\" capturar " + PRE_URL + ", una llave de API de pruebas y el id de un "
        "usuario con rostro registrado.",
        "Tocar <b>Transferir</b>. La demo muestra cada resultado y guarda una bitácora con porcentaje de aprobación y "
        "tiempos; \"Copiar bitácora\" la entrega en JSON para el informe de pruebas de campo.",
    ])
    f.append(P("Resultados en un dispositivo real", "h3"))
    f.append(table(
        ["Caso", "Resultado", "Detalle"],
        [
            ["Titular", "APPROVED", "3 de 3 votos de persona real, similitud 0.73. Total 3.2 s, 137 KB."],
            ["Otra persona", "REJECTED_MISMATCH", "Persona real (3 de 3 votos), similitud 0.17. Total 3.3 s."],
            ["Foto o video en pantalla", "REJECTED_SPOOF", "0 de 3 votos de persona real; la 1:1 también la rechazó."],
        ],
        [0.24, 0.26, 0.50],
    ))
    f.append(Spacer(1, 3))
    f.append(P("<font size='8.5' color='#585F65'>POCO F8 Ultra con Android 17, Wi-Fi, servicio face_id en la red local. "
               "24 de noviembre de 2026.</font>"))

    # 8. Siguientes pasos
    f.append(PageBreak())
    f += section(
        "Para arrancar",
        "Lista de integración y preguntas frecuentes",
    )
    f.append(table(
        ["Paso", "Qué sucede"],
        [
            ["1", "Se registran los rostros de los usuarios de prueba en el servicio PRE (panel o API)."],
            ["2", "El backend expone un endpoint que crea el token de sesión y regresa el id biométrico del cliente."],
            ["3", "La app instala la librería (repositorio Maven local) y registra el contrato en las pantallas de confirmación."],
            ["4", "La app lanza la verificación en las operaciones del piloto y guarda toLogJson() en su bitácora."],
            ["5", "Se define qué hacer en cada estado: reintento, validación adicional u otro factor."],
            ["6", "Cumplimiento revisa el aviso de privacidad y el consentimiento del enrolamiento."],
            ["7", "Pruebas de campo con la app demostrativa y con la app del banco en los celulares del piloto."],
        ],
        [0.1, 0.9],
    ))
    f.append(P("Preguntas frecuentes", "h3"))
    faq = [
        ("¿La app del banco es Flutter o React Native?",
         "Se integra igual, desde la parte Android: un canal nativo (MethodChannel en Flutter, un módulo nativo en "
         "React Native) lanza FaceVerifyContract y regresa el resultado a la capa híbrida."),
        ("¿Funciona en emuladores?",
         "En emuladores ARM sí; en x86 no. La cámara de un emulador no ve un rostro real, así que las pruebas de "
         "verificación se hacen en celulares."),
        ("¿Cuántos datos usa?",
         "Entre 137 y 173 KB por verificación (3 cuadros más la foto de la 1:1), medido en campo."),
    ]
    for q, a in faq:
        f.append(KeepTogether([P(f"<b>{q}</b>", "body"), P(a, "body")]))

    # Anexo
    anexo = [
        Spacer(1, 6),
        P("Anexo · Instalación manual del AAR", "h3"),
        P("Se copia <b>nebuia_faceverify_android-0.1.0.aar</b> a <font face='Courier'>app/libs</font>. Como un AAR "
          "suelto no trae la lista de sus dependencias, se agregan también:"),
        code("""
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
"""),
    ]
    f.append(KeepTogether(anexo))
    return f


def build(spec, contenido_fn, out_dir):
    DOC.clear()
    DOC.update(spec)
    out = os.path.join(out_dir, spec["archivo"])
    doc = BaseDocTemplate(
        out,
        pagesize=letter,
        title=spec["titulo"],
        author="NebuIA · Equipo de Identidad Digital",
        subject="Módulo NebuIA FaceVerify para la app Android de Banco Bancrea",
    )
    frame = Frame(M, 60, CONTENT_W, H - 66 - 60, leftPadding=0, rightPadding=0, topPadding=0, bottomPadding=0)
    cover_frame = Frame(M, 60, CONTENT_W, 10, leftPadding=0, rightPadding=0, topPadding=0, bottomPadding=0)
    doc.addPageTemplates([
        PageTemplate(id="cover", frames=[cover_frame], onPage=draw_cover),
        PageTemplate(id="inner", frames=[frame], onPage=draw_inner),
    ])
    doc.build(contenido_fn())
    print(os.path.abspath(out))


def main():
    out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(AQUI, "..")
    build(GUIA, contenido, out_dir)
    build(REGISTRO, contenido_registro, out_dir)


if __name__ == "__main__":
    main()
