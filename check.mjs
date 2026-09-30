// Comprobaciones sin navegador ni dependencias. Corren dentro de `npm run sync`.
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import assert from 'node:assert/strict';

const root = new URL('./', import.meta.url);
const html = readFileSync(new URL('www/index.html', root), 'utf8');

// 1. Una tecla cuyo data-insert es LaTeX necesita data-text: es lo que se escribe
//    en las lineas de texto, que no son LaTeX. Sin el, entra "\theta" en crudo.
const keys = [...html.matchAll(/<div class="math-key[^"]*"([^>]*)>/g)].map(m => m[1]);
assert.ok(keys.length > 40, `se esperaban >40 teclas, hay ${keys.length}`);

const sinText = keys
    .map(a => [/data-insert="([^"]*)"/.exec(a)?.[1], /data-text=/.test(a)])
    .filter(([insert, tiene]) => insert && !tiene && /\\|#\?/.test(insert))
    .map(([insert]) => insert);
assert.deepEqual(sinText, [], `teclas LaTeX sin data-text: ${sinText.join(', ')}`);

// 2. Todo getElementById del JS existe en el HTML.
const js = readFileSync(new URL('www/js/app.js', root), 'utf8');
const ids = new Set([...html.matchAll(/\bid="([^"]+)"/g)].map(m => m[1]));
const faltan = [...new Set([...js.matchAll(/getElementById\('([^']+)'\)/g)].map(m => m[1]))]
    .filter(id => !ids.has(id));
assert.deepEqual(faltan, [], `getElementById sin elemento: ${faltan.join(', ')}`);

// 3. Migracion v1 -> v2: la ruta donde se pierde el trabajo del estudiante.
//    Se ejecuta el app.js real; el cuerpo de DOMContentLoaded no llega a correr.
//    TextEncoder es global en el navegador, pero no en un contexto de vm pelado.
const ctx = { window: {}, document: { addEventListener() {} }, TextEncoder };
runInNewContext(js, ctx);

// counter distinto de lines.length+1 a proposito: si no, un bug que lo recalcule
// en vez de conservarlo daria el mismo numero y pasaria inadvertido.
const v1 = {
    lines: [{ id: 3, rawText: '2x=4', type: 'math' }, { id: 5, rawText: 'x=2', type: 'math' }],
    counter: 7,
    studentCode: 'A1'
};
const [doc] = ctx.legacyToDocs(v1);
assert.equal(doc.name, 'Procedimiento 1');
assert.deepEqual(doc.lines, v1.lines, 'la migracion debe conservar las lineas intactas');
assert.equal(doc.counter, 7, 'debe conservar el contador, no recalcularlo');
// longitud, no deepEqual: el array viene del realm del vm y no comparte prototipo
assert.equal(ctx.legacyToDocs({ lines: [] }).length, 0, 'v1 vacio no crea documento');
assert.equal(ctx.legacyToDocs(null).length, 0, 'v1 ausente no crea documento');
assert.equal(ctx.newDoc('x').counter, 1, 'documento nuevo empieza en 1');

// 4. Reordenar no pierde ni duplica lineas.
const lineas = [{ id: 1 }, { id: 2 }, { id: 3 }, { id: 4 }];
const orden = a => a.map(l => l.id).join(',');
assert.equal(orden(ctx.moveItem(lineas, 3, 1)), '1,4,2,3', 'subir del final al indice 1');
assert.equal(orden(ctx.moveItem(lineas, 0, 3)), '2,3,4,1', 'bajar del inicio al final');
assert.equal(orden(ctx.moveItem(lineas, 1, 1)), '1,2,3,4', 'mover al mismo sitio no cambia nada');
for (const [from, to] of [[-1, 0], [0, -1], [0, 4], [9, 0]]) {
    assert.equal(orden(ctx.moveItem(lineas, from, to)), '1,2,3,4', `fuera de rango ${from}->${to}`);
}
for (let from = 0; from < lineas.length; from++) {
    for (let to = 0; to < lineas.length; to++) {
        const out = ctx.moveItem(lineas, from, to);
        assert.equal(out.length, lineas.length, `mover ${from}->${to} cambia la cantidad`);
        assert.equal([...new Set(out.map(l => l.id))].length, 4, `mover ${from}->${to} duplica o pierde`);
    }
}
assert.equal(orden(lineas), '1,2,3,4', 'moveItem no debe mutar el arreglo original');

// 5. El nombre de archivo no puede llevar caracteres ilegales ni quedar cojo.
const ILEGALES = /[/\\:*?"<>|\u0000-\u001f]/;
for (const sucio of ['a/b', 'a\\b', 'a:b', 'a*b', 'a?b', 'a"b', 'a<b', 'a>b', 'a|b', 'a\nb', 'a\tb']) {
    assert.ok(!ILEGALES.test(ctx.sanitizeFilePart(sucio)), `queda ilegal en ${JSON.stringify(sucio)}`);
}
assert.equal(ctx.sanitizeFilePart('  A1/B2  '), 'A1B2', 'recorta los bordes');
assert.equal(ctx.sanitizeFilePart('nombre...'), 'nombre', 'quita los puntos finales');
assert.equal(ctx.sanitizeFilePart(null), '', 'null da cadena vacia');

assert.equal(ctx.buildExportName('A1', 'Taller', 'pdf', '2026-09-19'), 'A1 - Taller.pdf');
assert.equal(ctx.buildExportName('', 'Taller', 'pdf', '2026-09-19'), 'Taller.pdf', 'sin codigo no deja « - »');
assert.equal(ctx.buildExportName('A1', '', 'pdf', '2026-09-19'), 'A1.pdf', 'sin nombre no deja « - »');
assert.equal(ctx.buildExportName('', '', 'pdf', '2026-09-19'), 'MathPad 2026-09-19.pdf', 'sin nada, la fecha');
assert.equal(ctx.buildExportName(' / ', ' \\ ', 'pdf', '2026-09-19'), 'MathPad 2026-09-19.pdf',
    'si solo habia caracteres ilegales, tampoco queda cojo');

// El limite de ~255 se mide en bytes: las acentuadas ocupan dos en UTF-8.
const largo = ctx.buildExportName('á'.repeat(200), 'é'.repeat(200), 'pdf', '2026-09-19');
assert.ok(new TextEncoder().encode(largo).length <= 255, `nombre de ${new TextEncoder().encode(largo).length} bytes`);
assert.ok(largo.endsWith('.pdf'), 'el recorte debe conservar la extension');
assert.ok(!ILEGALES.test(largo), 'el nombre final no lleva ilegales');

// 6. Toda url() de un CSS vendorizado apunta a un archivo real. Es el fallo que
//    dejo los iconos en cuadritos, y ahora ademas protege el reapuntado a mano de
//    las fuentes de KaTeX hacia vendor/mathlive/fonts: si alguien re-vendoriza
//    KaTeX desde node_modules, esto falla en vez de romperse en silencio.
const vendor = new URL('www/vendor/', root);
const cssFiles = readdirSync(vendor, { recursive: true }).filter(f => String(f).endsWith('.css'));
assert.ok(cssFiles.length >= 2, `se esperaban >=2 CSS vendorizados, hay ${cssFiles.length}`);

const rotas = [];
let recursos = 0;
for (const rel of cssFiles) {
    const archivo = new URL(rel, vendor);
    for (const u of new Set([...readFileSync(archivo, 'utf8').matchAll(/url\(([^)"']+)\)/g)].map(m => m[1]))) {
        recursos++;
        if (!existsSync(new URL(u, archivo))) rotas.push(`${rel} -> ${u}`);
    }
}
assert.deepEqual(rotas, [], `url() que no resuelven:\n  ${rotas.join('\n  ')}`);

// 7. Panel inferior. Dos motivos independientes lo ocultan y no deben pisarse.
const panel = (mode, foco, plegado) => {
    const r = ctx.panelState(mode, foco, plegado);
    return `mode=${r.mode} keys=${r.keys}`;   // cadena: el objeto viene del realm del vm
};
assert.equal(panel('basic', false, false), 'mode=basic keys=true', 'sin nada de por medio, visible');
assert.equal(panel('qwerty', true, false), 'mode=qwerty keys=false', 'campo nativo enfocado aparta el panel');
assert.equal(panel('greek', false, true), 'mode=greek keys=false', 'plegado manual oculta las teclas');
assert.equal(panel('greek', true, true), 'mode=greek keys=false', 'ambos a la vez');
for (const mode of ['basic', 'qwerty', 'greek']) {
    for (const foco of [true, false]) {
        for (const plegado of [true, false]) {
            const r = ctx.panelState(mode, foco, plegado);
            assert.equal(r.mode, mode, 'la pestaña elegida nunca se pierde');
            assert.equal(r.keys, !foco && !plegado, `keys incoherente (${mode}/${foco}/${plegado})`);
        }
    }
}

// 7b. Que campo oculta el panel propio. El bug: las lineas de texto del editor son
//     <input type="text"> igual que #student-code, pero con inputmode="none" no abren
//     el teclado del sistema, asi que ocultarles el panel dejaba el teclado propio
//     parpadeando en cada pulsacion de «Texto».
const campo = (attrs) => ctx.abreTecladoNativo({ tagName: 'INPUT', type: 'text', inputMode: '', ...attrs });

assert.equal(campo({ inputMode: 'none' }), false, 'una linea de texto del editor NO oculta el panel');
assert.equal(campo({}), true, '#student-code si lo oculta');
assert.equal(campo({ type: 'checkbox', inputMode: '' }), false, 'las casillas del dialogo no cuentan');
assert.equal(ctx.abreTecladoNativo(null), false, 'sin foco, no cuenta');
assert.equal(ctx.abreTecladoNativo({ tagName: 'MATH-FIELD' }), false, 'un math-field no es un input');

// Los <input> reales del HTML, leidos del documento, no de una lista a mano.
const inputs = [...html.matchAll(/<input\b([^>]*)>/g)].map(m => m[1]);
assert.equal(inputs.length, 2, `se esperaban 2 <input> en el HTML, hay ${inputs.length}`);
for (const attrs of inputs) {
    const id = /id="([^"]+)"/.exec(attrs)?.[1];
    const tipo = /type="([^"]+)"/.exec(attrs)?.[1] || 'text';
    const esperado = tipo === 'text';   // ninguno del HTML lleva inputmode="none"
    assert.equal(ctx.abreTecladoNativo({ tagName: 'INPUT', type: tipo, inputMode: '' }), esperado,
        `abreTecladoNativo incorrecto para #${id}`);
}

// La linea de texto del editor se crea desde JS: se comprueba que siga poniendolo.
assert.ok(/setAttribute\('inputmode', 'none'\)/.test(js),
    'las lineas de texto necesitan inputmode="none": si no, se apilan los dos teclados');

// 8. Ni un solo dialogo del sistema: el WebView los dibuja fuera del documento,
//    sin CSS ni safe-area. Deben pasar todos por el dialogo propio.
for (const fn of ['prompt(', 'confirm(', 'alert(']) {
    assert.ok(!js.includes(fn), `queda un ${fn}) del sistema en app.js`);
}

// 9. La barra espaciadora necesita las dos formas: en LaTeX un espacio literal se
//    colapsa y no se ve, asi que inserta un comando de espaciado.
const espacio = /<div class="math-key[^"]*"([^>]*data-insert="\\;"[^>]*)>/.exec(html);
assert.ok(espacio, 'no se encontro la tecla de espacio con data-insert=\'\\;\'');
assert.ok(/data-text=" "/.test(espacio[1]), 'la tecla de espacio necesita data-text=" "');
assert.equal(ctx.isCaseLetter('\\;'), false, 'el espacio no debe cambiar de caja');

// 10. Digitos del qwerty, y que las mayusculas no los alteren.
const qwerty = html.split('Teclado QWERTY')[1].split('Teclado Griego')[0];
const inserts = [...qwerty.matchAll(/data-insert="([^"]*)"/g)].map(m => m[1]);
for (const d of '1234567890') {
    assert.ok(inserts.includes(d), `falta el digito ${d} en #qwerty-grid`);
    assert.equal(ctx.isCaseLetter(d), false, `el digito ${d} no debe cambiar de caja`);
}
for (const v of inserts) {
    assert.equal(ctx.isCaseLetter(v), /^[a-zñáéíóúü]$/.test(v), `isCaseLetter(${JSON.stringify(v)})`);
}

// 11. Exportacion. El bug de la barra de fraccion no era el grosor del borde:
//     html2canvas mide la linea base con un <img> que el preflight volvia block,
//     y pintaba todo el texto ~13px abajo, encima de la barra. Si alguien quita
//     la regla o re-genera styles.css sin ella, vuelve el numerador tachado.
const css = readFileSync(new URL('www/css/styles.css', root), 'utf8');
assert.ok(/body>div>img\{display:inline\}/.test(css), 'falta body>div>img{display:inline} en styles.css (npm run build:css)');
// La copia MathML oculta de KaTeX la pintaba html2canvas encima, desplazada.
assert.ok(/output: 'html'/.test(js), "la captura debe renderizar KaTeX con output: 'html'");

// 12. Exportar: los elegidos, en el orden del selector, sin vacios.
const L = (rawText, type = 'math') => ({ id: Math.random(), rawText, type });
const lote = [
    { name: 'Ej 1', lines: [L('Resolver la ecuación para x', 'text'), L('3x = 33'), L(''), L('x = \\frac{33}{11}')] },
    { name: 'Borrador', lines: [L(''), L('  ')] },
    { name: 'Ej 2', lines: [L('y=1')] },
    { name: 'Ej ñandú θ', lines: [L('el ángulo θ', 'text'), L('\\sqrt{2}')] },
    { name: 'Ej 4', lines: [L('z=0')] }
];
const nombres = a => a.map(d => d.name).join('|');
const todos = ctx.docsToExport(lote, [0, 1, 2, 3, 4]);
assert.equal(nombres(todos), 'Ej 1|Ej 2|Ej ñandú θ|Ej 4', 'todos menos el vacio');
assert.equal(nombres(ctx.docsToExport(lote, [4, 0, 3])), 'Ej 1|Ej ñandú θ|Ej 4', 'orden del selector, no el de las casillas');
assert.equal(ctx.docsToExport(lote, []).length, 0, 'nada elegido, nada exportado');

// Los numeros de linea cuentan tambien las vacias: son los mismos del editor.
assert.equal(ctx.promptLines(lote[0].lines).join('\n'),
    '[Línea 1] (Texto): Resolver la ecuación para x\n[Línea 2] (Ecuación): $$ 3x = 33 $$\n[Línea 4] (Ecuación): $$ x = \\frac{33}{11} $$');

// 13. Markdown para la IA: LaTeX literal, texto tal cual, nada se pierde.
const md = ctx.buildMarkdown(todos, '18737', '2026-10-13');
assert.ok(md.startsWith('# MathPad — Estudiante 18737\nFecha: 2026-10-13\n'), 'encabezado con codigo y fecha');
assert.ok(md.includes('\n## 1. Ej 1\n\n1. Resolver la ecuación para x\n2. $$3x = 33$$\n4. $$x = \\frac{33}{11}$$\n'),
    'lineas con su numero, el LaTeX sin tocar entre $$');
assert.ok(md.includes('1. el ángulo θ\n2. $$\\sqrt{2}$$'), 'texto tal cual, con tildes y griegas: el .md es UTF-8');
const encabezados = [...md.matchAll(/^## \d+\. (.*)$/gm)].map(m => m[1]);
assert.deepEqual(encabezados, todos.map(d => d.name), 'un encabezado por procedimiento, en orden');
for (const doc of todos) {
    for (const l of doc.lines.filter(l => l.rawText.trim())) {
        assert.ok(md.includes(l.type === 'text' ? l.rawText : `$$${l.rawText}$$`), `el .md pierde: ${l.rawText}`);
    }
}
assert.ok(ctx.buildMarkdown(todos, '', '2026-10-13').startsWith('# MathPad\n'), 'sin codigo no queda «Estudiante »');
assert.ok(/getElementById\('btn-md'\)/.test(js) && /text\/markdown/.test(js), 'el boton .md comparte con su MIME');

// 14. PDF: solo lo renderizado. Latin-1 para lo que va como texto.
assert.equal(ctx.toLatin1('áéíóú ñÑ ü ¿¡ ·'), 'áéíóú ñÑ ü ¿¡ ·', 'Latin-1 intacto');
assert.equal(ctx.toLatin1('Ej θ 😀'), 'Ej ? ?', 'lo de fuera queda en «?», no rompe la linea');

// El PDF real con jsPDF (la misma version que www/vendor). La imagen la pone el
// navegador: aqui se sustituye y se registra.
const { jsPDF } = await import('jspdf');
const exportar = async (studentCode) => {
    const pdf = new jsPDF({ unit: 'pt', format: 'a4' });
    const textos = [];
    const text = pdf.text.bind(pdf);
    pdf.text = (t, ...rest) => { textos.push([pdf.getCurrentPageInfo().pageNumber, String(t)]); return text(t, ...rest); };
    const pintados = [];
    await ctx.writePdf(pdf, {
        docs: todos, studentCode,
        // un procedimiento largo ocupa dos paginas: el codigo tiene que estar tambien en la segunda
        addRendered: (p, doc) => {
            pintados.push([p.getCurrentPageInfo().pageNumber, doc.name]);
            if (doc.name === 'Ej 2') p.addPage();
        }
    });
    return { pdf, textos, pintados };
};

const { pdf, textos, pintados } = await exportar('A07');
assert.equal(pintados.map(p => p[1]).join('|'), nombres(todos), 'el PDF pierde o desordena procedimientos');
assert.deepEqual(pintados.map(p => p[0]), [1, 2, 4, 5], 'cada procedimiento arranca en pagina nueva');
for (const [pagina, nombre] of pintados) {
    assert.ok(textos.some(([p, t]) => p === pagina && t === ctx.toLatin1(nombre)), `falta el titulo de «${nombre}»`);
}
const paginas = pdf.getNumberOfPages();
assert.equal(paginas, 5);
for (let p = 1; p <= paginas; p++) {
    assert.ok(textos.some(([q, t]) => q === p && t === 'Estudiante: A07'), `la pagina ${p} no lleva el codigo`);
}
assert.ok(textos.every(([, t]) => /^[\u0000-\u00ff]*$/.test(t)), 'se escribio texto fuera de Latin-1');
assert.ok(!textos.some(([, t]) => /Sección|\$\$|\\frac/.test(t)), 'el PDF ya no lleva LaTeX como texto');
assert.ok(!(await exportar('')).textos.some(([, t]) => t.startsWith('Estudiante')), 'sin codigo, sin «Estudiante: »');

// Lo que dejo la casilla LaTeX no debe quedar muerto.
for (const resto of ['includeLatex', 'optLatex', 'withLatex', 'opt-latex', 'capture-tex']) {
    assert.ok(!js.includes(resto) && !html.includes(resto) && !css.includes(resto), `queda «${resto}»`);
}

// 15. Guardar en Documents/MathPad sin pisar nada.
assert.equal(ctx.numberedName('A07 - 4 procedimientos.md', 1), 'A07 - 4 procedimientos.md', 'el primero queda tal cual');
assert.equal(ctx.numberedName('A07 - 4 procedimientos.md', 2), 'A07 - 4 procedimientos (2).md');
assert.equal(ctx.numberedName('v1.2 - Ej.pdf', 3), 'v1.2 - Ej (3).pdf', 'el sufijo va antes de la ultima extension');
const repetido = ctx.numberedName(ctx.buildExportName('á'.repeat(200), 'é'.repeat(200), 'pdf', '2026-09-19'), 12);
assert.ok(new TextEncoder().encode(repetido).length <= 255, `con sufijo, ${new TextEncoder().encode(repetido).length} bytes`);
assert.ok(repetido.endsWith(' (12).pdf'), 'el recorte conserva sufijo y extension');

assert.ok(/directory: 'DOCUMENTS', recursive: true/.test(js) && /`MathPad\/\$\{numberedName/.test(js),
    'guardar escribe en Documents/MathPad con recursive');
// Hasta Android 10 el plugin pide permiso: sin declararlo en el manifiesto,
// requestPermissions falla y guardar no funcionaria nunca en esos telefonos.
const manifest = readFileSync(new URL('android/app/src/main/AndroidManifest.xml', root), 'utf8');
for (const perm of ['READ_EXTERNAL_STORAGE', 'WRITE_EXTERNAL_STORAGE']) {
    assert.ok(new RegExp(`android.permission.${perm}"\\s+android:maxSdkVersion="29"`).test(manifest), `falta ${perm} (maxSdk 29) en el manifiesto`);
}
assert.ok(/requestLegacyExternalStorage="true"/.test(manifest), 'Android 10 necesita requestLegacyExternalStorage para escribir en Documents');

console.log(`ok — ${keys.length} teclas, ${ids.size} ids, migracion v1→v2, reordenar, nombres, panel, dialogos, ${recursos} url() vendorizadas, PDF por lotes, Markdown, guardar`);
