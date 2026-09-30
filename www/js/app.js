/* MathPad — lógica principal (sin dependencias de red) */

const STORAGE_KEY = 'mathpad:docs:v2';
const LEGACY_KEY = 'mathpad:lines:v1';   // se conserva: red de seguridad si v2 se corrompe

// --- Configuración de MathLive para funcionar 100% offline ---
if (window.MathfieldElement) {
    MathfieldElement.fontsDirectory = 'vendor/mathlive/fonts';
    MathfieldElement.soundsDirectory = null;      // no empaquetamos sonidos
}

function newDoc(name, lines = [], counter = null) {
    return {
        id: Date.now() + Math.random(),
        name,
        lines,
        counter: counter || (lines.length + 1)
    };
}

// v1 guardaba un unico procedimiento suelto. Pura y fuera del closure a proposito:
// es la ruta donde se pierde el trabajo del estudiante si falla, y asi se comprueba.
function legacyToDocs(data) {
    if (!data || !Array.isArray(data.lines) || data.lines.length === 0) return [];
    return [newDoc('Procedimiento 1', data.lines, data.counter)];
}

// Mueve el elemento de `from` a `to` y devuelve un arreglo nuevo. Fuera de rango
// o sin movimiento, devuelve una copia intacta. La usan las flechas y el arrastre.
// Con el modo nativo fuera, esto vuelve a ser trivial: que pestaña esta elegida y
// si las teclas se ven. Se ocultan por dos motivos independientes que no se pisan:
// un campo nativo enfocado (#student-code, los dialogos) o el plegado manual.
// Pura y fuera del closure para poder comprobarla sin navegador.
// Un <input> solo cuenta como nativo si de verdad abre el teclado del sistema.
// Las lineas de texto del editor tambien son <input type="text">, pero llevan
// inputmode="none" justamente para que no salga: esas necesitan el panel propio.
// Se mira el inputmode en vez de enumerar ids, asi un campo nuevo funciona solo.
// El filtro por type sigue haciendo falta: las casillas del dialogo son <input>.
function abreTecladoNativo(el) {
    return !!el && el.tagName === 'INPUT' && el.type === 'text' && el.inputMode !== 'none';
}

function panelState(mode, nativeFocused, collapsed) {
    return { mode, keys: !nativeFocused && !collapsed };
}

// Una tecla cambia de caja solo si es una letra. ',' y el espacio no, y si se les
// aplicara, la etiqueta «Espacio» se sobrescribiria. El espacio ademas inserta
// «\;», de dos caracteres, asi que tampoco pasa el filtro.
function isCaseLetter(v) {
    return typeof v === 'string' && v.length === 1 && v.toLowerCase() !== v.toUpperCase();
}

function moveItem(arr, from, to) {
    if (from < 0 || from >= arr.length || to < 0 || to >= arr.length || from === to) return arr.slice();
    const out = arr.slice();
    out.splice(to, 0, out.splice(from, 1)[0]);
    return out;
}

// Un nombre de archivo no puede llevar separadores de ruta ni caracteres de control.
// Se quitan tambien los puntos finales, que Windows descarta en silencio.
function sanitizeFilePart(value) {
    return String(value == null ? '' : value)
        .replace(/[/\\:*?"<>|]/g, '')
        .replace(/[\u0000-\u001f\u007f]/g, ' ')
        .replace(/\s+/g, ' ')
        .replace(/\.+$/, '')
        .trim();
}

// Recorta en bytes, no en caracteres: en UTF-8 una vocal acentuada ocupa dos y el
// limite de ~255 de muchos sistemas de archivos se mide en bytes.
// ponytail: quita de a un caracter; con un limite de 255 no compensa nada mejor.
function truncateBytes(text, maxBytes) {
    const enc = new TextEncoder();
    let out = text;
    while (enc.encode(out).length > maxBytes && out.length > 0) out = out.slice(0, -1);
    return out.trim();
}

// «codigo - nombre.ext». Si falta una parte se usa solo la otra, y si faltan las
// dos, un nombre con la fecha: nunca un « - algo.pdf» cojo.
function buildExportName(studentCode, docName, ext, today) {
    const parts = [sanitizeFilePart(studentCode), sanitizeFilePart(docName)].filter(Boolean);
    const base = parts.join(' - ') || `MathPad ${today}`;
    return `${truncateBytes(base, 255 - ext.length - 1)}.${ext}`;
}

// «nombre (2).ext» para no pisar un archivo guardado antes, sin pasar de 255 bytes.
// n = 1 deja el nombre tal cual.
function numberedName(fileName, n) {
    if (n === 1) return fileName;
    const dot = fileName.lastIndexOf('.');
    const tail = ` (${n})${fileName.slice(dot)}`;
    return truncateBytes(fileName.slice(0, dot), 255 - new TextEncoder().encode(tail).length) + tail;
}

// Un renglon por linea con contenido, con el mismo numero que en el editor. La usa
// «Evaluar» para el portapapeles.
function promptLines(lines) {
    return lines
        .map((l, i) => [l, i + 1])
        .filter(([l]) => l.rawText && l.rawText.trim() !== '')
        .map(([l, n]) => l.type === 'text'
            ? `[Línea ${n}] (Texto): ${l.rawText}`
            : `[Línea ${n}] (Ecuación): $$ ${l.rawText} $$`);
}

// Los elegidos (indices), en el orden del selector y sin los vacios: una pagina o
// un encabezado sin nada debajo no le sirven a nadie. Pura para comprobar que no se
// pierde ninguno. La usan el PDF y el Markdown.
function docsToExport(docs, picked) {
    return docs.filter((d, i) => picked.includes(i) && promptLines(d.lines).length > 0);
}

// Un archivo por estudiante para la IA. El LaTeX va literal entre $$ y el texto tal
// cual: el razonamiento escrito tambien se evalua. El numero es el del editor y el
// del PDF, asi que salta las lineas vacias.
function buildMarkdown(docs, studentCode, today) {
    const out = [studentCode ? `# MathPad — Estudiante ${studentCode}` : '# MathPad', `Fecha: ${today}`];
    docs.forEach((doc, i) => {
        out.push('', `## ${i + 1}. ${doc.name}`, '');
        doc.lines.forEach((l, j) => {
            if (!l.rawText || !l.rawText.trim()) return;
            out.push(`${j + 1}. ${l.type === 'text' ? l.rawText : `$$${l.rawText}$$`}`);
        });
    });
    return out.join('\n') + '\n';
}

// Las fuentes estandar de jsPDF son Latin-1: tildes y ñ salen bien, pero un
// caracter de fuera (una θ, un emoji) rompe la linea entera. Solo pasa por aqui el
// texto que se escribe como texto: nombres y codigo. Las formulas van en imagen.
function toLatin1(text) {
    return String(text).replace(/[^\u0000-ÿ]/gu, '?');
}

const PDF_MARGIN = 36;

// Cada procedimiento en pagina nueva, con su nombre y la imagen que pinta
// addRendered, y el codigo del estudiante arriba de todas las paginas: las hojas
// sueltas de 33 estudiantes se mezclan. addRendered la pone quien llama:
// html2canvas en el navegador, un sustituto en check.mjs.
async function writePdf(pdf, { docs, studentCode, addRendered }) {
    const pageW = pdf.internal.pageSize.getWidth();

    for (const [i, doc] of docs.entries()) {
        if (i > 0) pdf.addPage();
        pdf.setFont('helvetica', 'bold');
        pdf.setFontSize(14);
        const title = pdf.splitTextToSize(toLatin1(doc.name), pageW - PDF_MARGIN * 2);
        pdf.text(title, PDF_MARGIN, PDF_MARGIN, { baseline: 'top' });
        await addRendered(pdf, doc, PDF_MARGIN + title.length * 18 + 6);
    }

    if (!studentCode) return;
    pdf.setFont('helvetica', 'normal');
    pdf.setFontSize(9);
    for (let p = 1; p <= pdf.getNumberOfPages(); p++) {
        pdf.setPage(p);
        pdf.text(toLatin1(`Estudiante: ${studentCode}`), pageW - PDF_MARGIN, PDF_MARGIN / 2,
            { align: 'right', baseline: 'middle' });
    }
}

document.addEventListener('DOMContentLoaded', () => {

    // --- Estado ---
    let linesData = [];          // copia de trabajo del documento activo
    let activeLineId = null;
    let lineCounter = 1;
    let activeInputForKeyboard = null;
    let docs = [];               // [{ id, name, lines, counter }]
    let activeDocId = null;

    // --- DOM ---
    const editorArea = document.getElementById('editor-area');
    const btnNewLine = document.getElementById('btn-new-line');
    const btnClear = document.getElementById('btn-clear');
    const keyboardGrid = document.getElementById('keyboard-grid');
    const tabBasic = document.getElementById('tab-basic');
    const tabGreek = document.getElementById('tab-greek');
    const tabQwerty = document.getElementById('tab-qwerty');
    const qwertyGrid = document.getElementById('qwerty-grid');
    const btnShift = document.getElementById('btn-shift');
    const greekGrid = document.getElementById('greek-grid');
    const btnRenderLine = document.getElementById('btn-render-line');
    const btnShare = document.getElementById('btn-share');
    const btnEvalIA = document.getElementById('btn-eval-ia');
    const studentCodeInput = document.getElementById('student-code');
    const captureStage = document.getElementById('capture-stage');
    const docPicker = document.getElementById('doc-picker');
    const docButton = document.getElementById('doc-button');
    const docName = document.getElementById('doc-name');
    const docMenu = document.getElementById('doc-menu');
    const dialogBackdrop = document.getElementById('dialog-backdrop');
    const dialogTitle = document.getElementById('dialog-title');
    const dialogInput = document.getElementById('dialog-input');
    const dialogList = document.getElementById('dialog-list');
    const dialogOk = document.getElementById('dialog-ok');
    const dialogCancel = document.getElementById('dialog-cancel');
    const dialogAlt = document.getElementById('dialog-alt');
    const btnPdf = document.getElementById('btn-pdf');
    const btnMd = document.getElementById('btn-md');
    const keyboardContainer = document.getElementById('keyboard-container');
    const btnToggleKeyboard = document.getElementById('btn-toggle-keyboard');
    let keyboardCollapsed = false;   // plegado manual, solo cuando el panel esta en juego
    let panelMode = 'basic';         // 'basic' | 'qwerty' | 'greek'

    // [id, pestaña, rejilla]
    const TABS = [
        ['basic', tabBasic, keyboardGrid],
        ['qwerty', tabQwerty, qwertyGrid],
        ['greek', tabGreek, greekGrid]
    ];

    // --- Persistencia ---
    function currentDoc() {
        return docs.find(d => d.id === activeDocId);
    }

    function save() {
        const doc = currentDoc();
        if (doc) {
            doc.lines = linesData;
            doc.counter = lineCounter;
        }
        try {
            localStorage.setItem(STORAGE_KEY, JSON.stringify({
                docs,
                activeDocId,
                studentCode: studentCodeInput.value
            }));
        } catch (e) {
            console.warn('No se pudo guardar:', e);
        }
    }

    // No borra LEGACY_KEY: si algo sale mal, el trabajo sigue ahi.
    function migrateLegacy() {
        try {
            const raw = localStorage.getItem(LEGACY_KEY);
            if (!raw) return;
            const data = JSON.parse(raw);
            if (data && data.studentCode) studentCodeInput.value = data.studentCode;
            docs = legacyToDocs(data);
        } catch (e) {
            console.warn('No se pudo migrar v1:', e);
        }
    }

    function load() {
        try {
            const raw = localStorage.getItem(STORAGE_KEY);
            if (raw) {
                const data = JSON.parse(raw) || {};
                if (Array.isArray(data.docs)) docs = data.docs;
                activeDocId = data.activeDocId;
                if (data.studentCode) studentCodeInput.value = data.studentCode;
            } else {
                migrateLegacy();
            }
        } catch (e) {
            console.warn('No se pudo cargar:', e);
        }

        if (docs.length === 0) docs = [newDoc('Procedimiento 1')];
        if (!currentDoc()) activeDocId = docs[0].id;

        loadDoc(activeDocId);
        return linesData.length > 0;
    }

    // --- Dialogo propio ---
    // Un solo elemento sirve para pedir texto y para confirmar: la diferencia es si
    // el campo se muestra. Devuelve una promesa, asi los llamadores quedan lineales.
    let dialogResolve = null;

    function dialogOpen() {
        return !dialogBackdrop.hidden;
    }

    function closeDialog(resultado) {
        if (!dialogResolve) return;
        const resolver = dialogResolve;
        dialogResolve = null;
        dialogBackdrop.hidden = true;
        document.activeElement?.blur();   // cierra el teclado del sistema
        syncKeyboardPanel();
        resolver(resultado);
    }

    // Lo que devuelve el dialogo al cerrarse: el texto, true/false al confirmar o,
    // con casillas, los indices marcados. Cancelar da null (texto) o false.
    function dialogValue(ok) {
        if (!ok) return dialogInput.hidden ? false : null;
        if (!dialogList.hidden) {
            return [...dialogList.querySelectorAll('input')].flatMap((c, i) => c.checked ? [i] : []);
        }
        return dialogInput.hidden ? true : dialogInput.value.trim();
    }

    // value === null: dialogo de confirmar, sin campo de texto. items: una casilla
    // marcada por cada nombre.
    // altLabel: un tercer boton, que resuelve con 'alt'.
    function askDialog(titulo, value, okLabel, items = null, altLabel = null) {
        closeDialog(null);               // nunca dos abiertos a la vez
        return new Promise((resolve) => {
            dialogResolve = resolve;
            dialogTitle.textContent = titulo;
            dialogInput.hidden = value === null;
            dialogInput.value = value === null ? '' : value;
            dialogList.hidden = !items;
            dialogList.innerHTML = '';
            (items || []).forEach(name => {
                const label = document.createElement('label');
                label.className = 'dialog-check';
                const box = document.createElement('input');
                box.type = 'checkbox';
                box.checked = true;
                box.addEventListener('change', syncDialogOk);
                label.append(box, name);
                dialogList.appendChild(label);
            });
            dialogOk.textContent = okLabel || 'Aceptar';
            dialogAlt.hidden = !altLabel;
            dialogAlt.textContent = altLabel || '';
            dialogBackdrop.hidden = false;
            syncDialogOk();
            if (value === null) {
                dialogOk.focus();
            } else {
                dialogInput.focus();     // abre el teclado del sistema; el panel propio se aparta solo
                dialogInput.select();
            }
            syncKeyboardPanel();
        });
    }

    const askText = (titulo, value) => askDialog(titulo, value === undefined ? '' : value, 'Guardar');
    const askConfirm = (titulo) => askDialog(titulo, null, 'Borrar');

    // Un nombre vacio o ninguna casilla no sirven: se deshabilita el boton.
    function syncDialogOk() {
        dialogOk.disabled = (!dialogInput.hidden && dialogInput.value.trim() === '') ||
            (!dialogList.hidden && !dialogList.querySelector('input:checked'));
    }

    dialogInput.addEventListener('input', syncDialogOk);
    dialogOk.addEventListener('click', () => closeDialog(dialogValue(true)));
    dialogCancel.addEventListener('click', () => closeDialog(dialogValue(false)));
    dialogAlt.addEventListener('click', () => closeDialog('alt'));

    // Tocar fuera cierra; el clic en el propio dialogo no burbujea hasta aqui.
    dialogBackdrop.addEventListener('pointerdown', (e) => {
        if (e.target === dialogBackdrop) closeDialog(dialogValue(false));
    });

    dialogBackdrop.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') {
            closeDialog(dialogValue(false));
            return;
        }
        if (e.key === 'Enter' && !dialogOk.disabled) {
            e.preventDefault();
            closeDialog(dialogValue(true));
            return;
        }
        if (e.key !== 'Tab') return;
        // Foco atrapado: el tabulador solo circula entre los controles del dialogo.
        const focusables = [dialogInput, ...dialogList.querySelectorAll('input'), dialogCancel, dialogAlt, dialogOk]
            .filter(el => !el.hidden);
        const i = focusables.indexOf(document.activeElement);
        const paso = e.shiftKey ? -1 : 1;
        focusables[(i + paso + focusables.length) % focusables.length].focus();
        e.preventDefault();
    });

    function renderDocMenu() {
        docName.textContent = currentDoc() ? currentDoc().name : '';
        docMenu.innerHTML = '';

        const opcion = (texto, onClick, activa) => {
            const li = document.createElement('li');
            li.className = 'doc-option';
            li.textContent = texto;
            li.setAttribute('role', 'option');
            li.setAttribute('aria-selected', String(!!activa));
            li.addEventListener('click', onClick);
            docMenu.appendChild(li);
        };

        docs.forEach(d => opcion(d.name, () => {
            closeDocMenu();
            save();                  // vuelca el actual antes de soltarlo
            loadDoc(d.id);
            save();                  // persiste cual quedo activo
        }, d.id === activeDocId));

        const sep = document.createElement('li');
        sep.className = 'doc-sep';
        sep.setAttribute('role', 'presentation');
        docMenu.appendChild(sep);

        // Sin esto el documento inicial se llamaba siempre «Procedimiento 1» y no
        // habia forma de cambiarlo: de ahi que el nombre del PDF pareciera generico.
        opcion('✏️ Renombrar…', async () => {
            closeDocMenu();
            const nuevo = await askText('Nuevo nombre del procedimiento', currentDoc().name);
            if (!nuevo) return;          // cancelado: se conserva el anterior
            currentDoc().name = nuevo;
            renderDocMenu();
            save();
        });

        // Casillas y no «exportar todos» a secas: en el taller conviven los ejercicios
        // terminados con borradores. Salen todas marcadas, asi que exportar todo
        // sigue siendo un solo toque.
        opcion('📄 PDF de varios…', async () => {
            closeDocMenu();
            save();
            const picked = await askDialog('Procedimientos para el PDF', null, 'Exportar', docs.map(d => d.name));
            if (picked) exportPdf(picked);
        });

        opcion('➕ Nuevo…', async () => {
            closeDocMenu();
            const name = await askText('Nombre del procedimiento');
            if (!name) return;
            save();
            const doc = newDoc(name);
            docs.push(doc);
            loadDoc(doc.id);
            createNewLine();         // guarda al final
        });
    }

    function docMenuOpen() {
        return !docMenu.hidden;
    }

    function closeDocMenu() {
        docMenu.hidden = true;
        docButton.setAttribute('aria-expanded', 'false');
    }

    docButton.addEventListener('click', () => {
        if (docMenuOpen()) {
            closeDocMenu();
            return;
        }
        docMenu.hidden = false;
        docButton.setAttribute('aria-expanded', 'true');
    });

    document.addEventListener('pointerdown', (e) => {
        if (docMenuOpen() && !docPicker.contains(e.target)) closeDocMenu();
    });

    function loadDoc(id) {
        activeDocId = id;
        const doc = currentDoc();
        linesData = doc.lines;
        lineCounter = doc.counter;
        activeLineId = null;
        renderDocMenu();
        renderEditor();
    }

    // --- Edición ---
    function createNewLine(type = 'math') {
        const id = lineCounter++;
        linesData.push({ id, rawText: '', type });
        activeLineId = id;
        renderEditor();
        save();
    }

    // scrollToIndex: null = al final (linea nueva). Un indice = deja esa linea a la
    // vista, que es lo que hace falta al reordenar; el salto al final estorbaria.
    function renderEditor(scrollToIndex = null) {
        editorArea.innerHTML = '';
        activeInputForKeyboard = null;

        linesData.forEach((lineObj, index) => {
            const lineEl = document.createElement('div');
            lineEl.className = 'line-container' + (lineObj.id === activeLineId ? ' active' : '');
            lineEl.dataset.index = index;   // lo lee elementFromPoint al arrastrar

            const numEl = document.createElement('div');
            numEl.className = 'line-number';
            numEl.textContent = (index + 1) + '.';   // la profesora cuenta desde 1

            const contentEl = document.createElement('div');
            contentEl.className = 'line-content w-full flex items-center';

            if (lineObj.type === 'text') {
                // --- Línea de texto explicativo ---
                const input = document.createElement('input');
                input.type = 'text';
                input.value = lineObj.rawText;
                input.className = 'w-full bg-transparent outline-none text-gray-700 font-sans p-2 text-base';
                input.placeholder = index === 0
                    ? 'Escribe el enunciado del problema aquí...'
                    : 'Describe tu paso aquí (Ej. Despejando x)...';
                // Evita que Android abra su propio teclado encima del nuestro
                input.setAttribute('inputmode', 'none');
                input.setAttribute('autocomplete', 'off');
                input.setAttribute('autocorrect', 'off');
                input.setAttribute('autocapitalize', 'off');
                input.spellcheck = false;

                if (lineObj.id === activeLineId) {
                    input.classList.add('border', 'border-gray-300', 'rounded', 'bg-gray-50');
                    activeInputForKeyboard = input;
                    input.addEventListener('input', (e) => {
                        lineObj.rawText = e.target.value;
                        save();
                    });
                    setTimeout(() => input.focus(), 50);
                } else {
                    input.readOnly = true;
                    input.style.border = '1px solid transparent';
                    input.addEventListener('click', () => {
                        activeLineId = lineObj.id;
                        renderEditor();
                    });
                }
                contentEl.appendChild(input);

            } else {
                // --- Línea matemática (MathLive) ---
                const mf = document.createElement('math-field');
                mf.value = lineObj.rawText;
                mf.mathVirtualKeyboardPolicy = 'manual';

                if (lineObj.id === activeLineId) {
                    mf.className = 'inline-input';
                    mf.addEventListener('input', () => {
                        lineObj.rawText = mf.value;
                        save();
                    });
                    activeInputForKeyboard = mf;
                    setTimeout(() => {
                        mf.focus();
                        if (window.mathVirtualKeyboard) window.mathVirtualKeyboard.hide();
                    }, 50);
                } else {
                    mf.readOnly = true;
                    mf.style.border = '1px solid transparent';
                    mf.style.padding = '8px';
                    mf.style.backgroundColor = 'transparent';
                    mf.style.outline = 'none';

                    const activateLine = () => {
                        if (activeLineId !== lineObj.id) {
                            activeLineId = lineObj.id;
                            renderEditor();
                        }
                    };
                    mf.addEventListener('focus', activateLine);
                    mf.addEventListener('click', activateLine);
                }
                contentEl.appendChild(mf);
            }

            const handle = document.createElement('div');
            handle.className = 'drag-handle w-6 shrink-0 self-stretch flex items-center justify-center text-gray-300 active:text-blue-600';
            handle.innerHTML = '<i class="fa-solid fa-grip-vertical"></i>';
            handle.setAttribute('aria-label', `Arrastrar la línea ${index + 1}`);
            handle.addEventListener('pointerdown', (e) => startDrag(e, index));

            lineEl.appendChild(handle);
            lineEl.appendChild(numEl);
            lineEl.appendChild(contentEl);

            // --- Reordenar y borrar ---
            const actionEl = document.createElement('div');
            actionEl.className = 'flex items-center justify-center shrink-0';

            // Click normal, no bindKey: aqui se re-renderiza igual, no hay foco que conservar.
            const arrow = (icon, label, to) => {
                const b = document.createElement('button');
                b.className = 'w-10 h-10 rounded-full flex items-center justify-center text-gray-400 active:text-blue-600 disabled:opacity-25 transition-colors focus:outline-none';
                b.innerHTML = `<i class="fa-solid ${icon}"></i>`;
                b.setAttribute('aria-label', label);
                b.disabled = to < 0 || to >= linesData.length;   // a la vista, no escondida
                b.addEventListener('click', (e) => {
                    e.stopPropagation();
                    moveLine(index, to);
                });
                return b;
            };

            actionEl.appendChild(arrow('fa-chevron-up', `Subir la línea ${index + 1}`, index - 1));
            actionEl.appendChild(arrow('fa-chevron-down', `Bajar la línea ${index + 1}`, index + 1));

            const deleteBtn = document.createElement('button');
            deleteBtn.setAttribute('aria-label', `Borrar la línea ${index + 1}`);
            deleteBtn.className = 'text-gray-300 active:text-red-500 w-10 h-10 rounded-full flex items-center justify-center transition-colors focus:outline-none';
            deleteBtn.title = 'Borrar línea';
            deleteBtn.innerHTML = '<i class="fa-solid fa-trash-can"></i>';
            if (lineObj.id === activeLineId) {
                deleteBtn.classList.replace('text-gray-300', 'text-red-400');
            }

            deleteBtn.addEventListener('click', (e) => {
                e.stopPropagation();
                linesData = linesData.filter(l => l.id !== lineObj.id);
                if (activeLineId === lineObj.id) {
                    activeLineId = null;
                    activeInputForKeyboard = null;
                }
                if (linesData.length === 0) {
                    createNewLine('math');
                } else {
                    renderEditor();
                    save();
                }
            });

            actionEl.appendChild(deleteBtn);
            lineEl.appendChild(actionEl);
            editorArea.appendChild(lineEl);
        });

        syncKeyboardPanel();

        if (scrollToIndex === null) {
            editorArea.scrollTop = editorArea.scrollHeight;
        } else {
            editorArea.children[scrollToIndex]?.scrollIntoView({ block: 'nearest' });
        }
    }

    // Unico sitio que decide que se ve en el panel inferior. Con una linea de texto
    // activa manda el teclado del sistema: apilarle encima el propio dejaba el
    // editor en una franja de una linea. La barra de acciones nunca se oculta,
    // asi queda apoyada justo sobre el teclado nativo.
    function syncKeyboardPanel() {
        const st = panelState(panelMode, abreTecladoNativo(document.activeElement), keyboardCollapsed);

        TABS.forEach(([id, tab, grid]) => {
            const on = id === st.mode;
            tab.classList.toggle('text-blue-600', on);
            tab.classList.toggle('border-b-2', on);
            tab.classList.toggle('border-blue-600', on);
            tab.classList.toggle('text-gray-500', !on);
            grid.style.display = on ? (id === 'qwerty' ? 'flex' : 'grid') : 'none';
        });

        keyboardContainer.style.display = st.keys ? '' : 'none';
        btnToggleKeyboard.innerHTML = keyboardCollapsed
            ? '<i class="fa-solid fa-chevron-up"></i>'
            : '<i class="fa-solid fa-chevron-down"></i>';
    }

    function moveLine(from, to) {
        const moved = linesData[from];
        linesData = moveItem(linesData, from, to);
        save();
        renderEditor(linesData.indexOf(moved));   // la linea movida queda a la vista
    }

    // --- Arrastrar para reordenar ---
    // No se re-renderiza durante el gesto: eso destruiria el math-field que esta bajo
    // el dedo y rompeia la captura del puntero. Solo se marca el destino, y se
    // confirma una unica vez al soltar.
    let drag = null;

    function markDropTarget(index) {
        [...editorArea.children].forEach((row, i) => row.classList.toggle('drop-target', i === index));
    }

    function startDrag(e, from) {
        if (linesData.length < 2) return;
        e.preventDefault();                       // sin esto el gesto se lo lleva el scroll
        drag = { from, to: from, handle: e.currentTarget };
        editorArea.children[from].classList.add('dragging');
        e.currentTarget.setPointerCapture(e.pointerId);
        e.currentTarget.addEventListener('pointermove', onDragMove);
        e.currentTarget.addEventListener('pointerup', endDrag);
        e.currentTarget.addEventListener('pointercancel', endDrag);
    }

    function onDragMove(e) {
        if (!drag) return;
        const row = document.elementFromPoint(e.clientX, e.clientY);
        const target = row && row.closest ? row.closest('.line-container') : null;
        if (target && target.dataset.index !== undefined) {
            drag.to = Number(target.dataset.index);
            markDropTarget(drag.to);
        }
        // Desplaza al acercarse a los bordes, para poder mover mas alla de lo visible.
        // ponytail: solo avanza mientras el dedo se mueve; si hiciera falta que siga
        // con el dedo quieto, un bucle con requestAnimationFrame.
        const box = editorArea.getBoundingClientRect();
        if (e.clientY < box.top + 48) editorArea.scrollTop -= 12;
        else if (e.clientY > box.bottom - 48) editorArea.scrollTop += 12;
    }

    function endDrag(e) {
        if (!drag) return;
        const { from, to, handle } = drag;
        drag = null;
        handle.removeEventListener('pointermove', onDragMove);
        handle.removeEventListener('pointerup', endDrag);
        handle.removeEventListener('pointercancel', endDrag);
        try { handle.releasePointerCapture(e.pointerId); } catch (err) { /* ya liberado */ }
        if (to !== from) moveLine(from, to);
        else renderEditor(from);                  // limpia las marcas del arrastre
    }

    // Salir del modo edicion. Devuelve si habia algo que cerrar (lo usa el boton atras).
    function deactivate() {
        if (activeLineId === null) return false;
        document.activeElement?.blur();   // cierra el teclado del sistema si estaba abierto
        activeLineId = null;
        renderEditor();
        return true;
    }

    function hasContent() {
        return linesData.some(l => l.rawText && l.rawText.trim() !== '');
    }

    // --- Evaluar: copiar el procedimiento como texto plano para una IA ---

    function buildPromptText() {
        const studentCode = studentCodeInput.value.trim();
        let promptText = '';

        if (studentCode !== '') {
            promptText += `Estudiante: ${studentCode}\n\n`;
        }

        return promptText + promptLines(linesData).map(l => l + '\n').join('');
    }

    // Capacitor sirve por https://localhost y `npm run serve` por http://localhost:
    // los dos son contextos seguros, asi que la API moderna siempre esta disponible.
    async function copyToClipboard(text) {
        try {
            await navigator.clipboard.writeText(text);
            return true;
        } catch (e) {
            console.error('Error al copiar:', e);
            return false;
        }
    }

    btnEvalIA.addEventListener('click', async () => {
        deactivate();

        if (!hasContent()) {
            showToast('No hay contenido para evaluar');
            return;
        }

        const ok = await copyToClipboard(buildPromptText());
        showToast(ok ? '¡Procedimiento copiado para la IA!' : 'No se pudo copiar el texto');
    });

    studentCodeInput.addEventListener('input', save);

    // --- Compartir como imagen ---
    // html2canvas NO ve dentro del Shadow DOM de MathLive, así que reconstruimos
    // el procedimiento con KaTeX (DOM normal) en un lienzo oculto y capturamos eso.
    function buildCaptureStage(lines) {
        captureStage.innerHTML = '';
        lines.forEach((lineObj, index) => {
            if (!lineObj.rawText || !lineObj.rawText.trim()) return;

            const row = document.createElement('div');
            row.className = 'capture-line';

            const num = document.createElement('div');
            num.className = 'capture-num';
            num.textContent = (index + 1) + '.';

            const body = document.createElement('div');
            if (lineObj.type === 'text') {
                body.textContent = lineObj.rawText;
                body.style.color = '#374151';
            } else {
                try {
                    // output 'html': sin la copia MathML oculta. html2canvas no
                    // respeta el clip que la esconde y la pintaba encima.
                    body.innerHTML = katex.renderToString(lineObj.rawText, {
                        throwOnError: false,
                        displayMode: true,
                        output: 'html',
                        macros: { '\\placeholder': '\\square' }
                    });
                } catch (e) {
                    body.textContent = lineObj.rawText;
                }
            }

            row.appendChild(num);
            row.appendChild(body);
            captureStage.appendChild(row);
        });
    }

    // Uno solo: su nombre. Varios: «N procedimientos», el codigo ya dice de quien son.
    function exportName(ext, list = [currentDoc()]) {
        return buildExportName(
            studentCodeInput.value,
            list.length === 1 ? list[0]?.name ?? '' : `${list.length} procedimientos`,
            ext,
            new Date().toISOString().slice(0, 10)
        );
    }

    const isNative = () => !!window.Capacitor?.isNativePlatform?.();

    function blobToBase64(blob) {
        return new Promise((resolve) => {
            const reader = new FileReader();
            reader.onloadend = () => resolve(String(reader.result).split(',')[1]);
            reader.readAsDataURL(blob);
        });
    }

    function downloadBlob(blob, fileName) {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = fileName;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
        showToast(fileName.endsWith('.png') ? 'Imagen descargada' : 'Archivo descargado');
    }

    // Compartir: enviar a otra app (WhatsApp, correo). CACHE basta, es de paso.
    async function shareBlob(blob, fileName) {
        if (isNative()) {
            const { Filesystem, Share } = window.Capacitor.Plugins;
            const written = await Filesystem.writeFile({
                path: fileName,
                data: await blobToBase64(blob),
                directory: 'CACHE'
            });
            await Share.share({
                title: 'Mi Procedimiento Matemático',
                files: [written.uri]
            });
            return;
        }

        // Ruta web (navegador de escritorio o móvil)
        const file = new File([blob], fileName, { type: blob.type });
        if (navigator.canShare && navigator.canShare({ files: [file] })) {
            await navigator.share({ title: 'Mi Procedimiento Matemático', files: [file] });
            return;
        }
        downloadBlob(blob, fileName);
    }

    // Guardar: Documents/MathPad, la carpeta publica que ve cualquier gestor de
    // archivos. Nunca sobrescribe: el nombre se repite entre contenidos distintos
    // («Procedimiento 1») y en Android 11+ un archivo de una instalacion anterior
    // ni siquiera se puede pisar. Si esta ocupado, prueba «nombre (2)», «(3)»...
    // Solo Android 10 o anterior pide permiso; el plugin da el resto por concedido.
    async function saveBlob(blob, fileName) {
        if (!isNative()) {
            downloadBlob(blob, fileName);        // en el navegador, guardar es descargar
            return;
        }
        const { Filesystem } = window.Capacitor.Plugins;
        let perm = await Filesystem.checkPermissions();
        if (perm.publicStorage !== 'granted') perm = await Filesystem.requestPermissions();
        if (perm.publicStorage !== 'granted') {
            showToast('Sin permiso de almacenamiento. Actívalo en Ajustes > Apps > MathPad.', 6000);
            return;
        }

        const data = await blobToBase64(blob);
        for (let n = 1; n <= 99; n++) {
            const path = `MathPad/${numberedName(fileName, n)}`;
            try {
                await Filesystem.stat({ path, directory: 'DOCUMENTS' });
                continue;                        // existe: siguiente numero
            } catch (e) { /* no existe: libre */ }
            try {
                await Filesystem.writeFile({ path, data, directory: 'DOCUMENTS', recursive: true });
                showToast(`Guardado en Documents/${path}`, 6000);
                return;
            } catch (e) {
                console.warn('No se pudo escribir', path, e);   // ocupado sin verse: siguiente
            }
        }
        showToast('No se pudo guardar el archivo');
    }

    // Antes de generar nada: si se cancela, no se hace el trabajo.
    async function askDestination(what) {
        const r = await askDialog(`¿Qué hacer con el ${what}?`, null, 'Guardar', null, 'Compartir');
        return r === 'alt' ? shareBlob : r === true ? saveBlob : null;
    }

    async function renderCanvas(lines) {
        buildCaptureStage(lines);
        await new Promise(r => setTimeout(r, 250)); // deja que KaTeX pinte
        return html2canvas(captureStage, {
            backgroundColor: '#ffffff',
            scale: 2,
            logging: false
        });
    }

    btnShare.addEventListener('click', async () => {
        deactivate();

        if (!hasContent()) {
            showToast('No hay contenido para compartir');
            return;
        }

        showToast('Generando imagen...');
        try {
            const canvas = await renderCanvas(linesData);

            canvas.toBlob(async (blob) => {
                if (!blob) {
                    showToast('Error al generar imagen');
                    return;
                }
                try {
                    await shareBlob(blob, exportName('png'));
                } catch (err) {
                    console.log('Compartir cancelado o falló:', err);
                }
            }, 'image/png');

        } catch (error) {
            console.error('Error html2canvas:', error);
            showToast('Error al procesar la imagen');
        }
    });

    // Pinta el procedimiento desde `top` y corta solo entre filas: una ecuacion
    // nunca queda partida entre dos paginas.
    // ponytail: una sola fila mas alta que una pagina se sale por abajo; si llega a
    // pasar, escalar ese trozo para que quepa.
    async function addRendered(pdf, doc, top) {
        const canvas = await renderCanvas(doc.lines);
        const margin = PDF_MARGIN;
        const width = pdf.internal.pageSize.getWidth() - margin * 2;
        const bottom = pdf.internal.pageSize.getHeight() - margin;
        const pt = width / captureStage.offsetWidth;         // puntos del PDF por px CSS
        const k = canvas.width / captureStage.offsetWidth;   // px del lienzo por px CSS
        const ends = [...captureStage.children].map(r => r.offsetTop + r.offsetHeight);

        const slice = (from, to, y) => {
            const part = document.createElement('canvas');
            part.width = canvas.width;
            part.height = Math.ceil((to - from) * k);
            part.getContext('2d').drawImage(canvas, 0, -from * k);
            pdf.addImage(part.toDataURL('image/png'), 'PNG', margin, y, width, (to - from) * pt);
        };

        let from = 0;
        let y = top;
        ends.forEach((end, i) => {
            const next = ends[i + 1];
            if (next !== undefined && y + (next - from) * pt <= bottom) return;   // cabe una mas
            slice(from, end, y);
            if (next === undefined) return;
            pdf.addPage();
            y = margin;
            from = end;
        });
    }

    // picked: indices en `docs`. Un solo camino para el individual y para el lote.
    async function exportPdf(picked) {
        deactivate();
        save();                          // doc.lines al dia con lo que hay en pantalla
        const chosen = docsToExport(docs, picked);
        if (chosen.length === 0) {
            showToast('No hay contenido para exportar');
            return;
        }

        const deliver = await askDestination('PDF');
        if (!deliver) return;

        showToast('Generando PDF...');
        try {
            const pdf = new window.jspdf.jsPDF({ unit: 'pt', format: 'a4' });
            await writePdf(pdf, {
                docs: chosen,
                studentCode: studentCodeInput.value.trim(),
                addRendered
            });
            await deliver(pdf.output('blob'), exportName('pdf', chosen));
        } catch (error) {
            console.error('Error al generar o entregar el PDF:', error);
            showToast('No se pudo completar el PDF');
        }
    }

    btnPdf.addEventListener('click', () => exportPdf([docs.indexOf(currentDoc())]));

    // Todos los procedimientos del estudiante en un solo .md, sin preguntar: es lo
    // que se le pasa a la IA y un ejercicio de menos es una nota injusta.
    btnMd.addEventListener('click', async () => {
        deactivate();
        save();
        const chosen = docsToExport(docs, docs.map((_, i) => i));
        if (chosen.length === 0) {
            showToast('No hay contenido para exportar');
            return;
        }
        const deliver = await askDestination('Markdown');
        if (!deliver) return;
        const today = new Date().toISOString().slice(0, 10);
        const md = buildMarkdown(chosen, studentCodeInput.value.trim(), today);
        try {
            await deliver(new Blob([md], { type: 'text/markdown' }), exportName('md', chosen));
        } catch (error) {
            console.log('Compartir o guardar cancelado o falló:', error);
        }
    });

    // --- Teclado matemático ---
    // plainText = data-text de la tecla: su forma legible para las lineas de
    // texto, que no son LaTeX. Solo lo llevan las teclas donde ambas difieren.
    function insertTextAtCursor(textToInsert, plainText) {
        if (!activeInputForKeyboard) return;

        if (activeInputForKeyboard.tagName && activeInputForKeyboard.tagName.toLowerCase() === 'input') {
            const txt = plainText || textToInsert;

            const start = activeInputForKeyboard.selectionStart;
            const text = activeInputForKeyboard.value;
            activeInputForKeyboard.value = text.substring(0, start) + txt + text.substring(activeInputForKeyboard.selectionEnd);
            activeInputForKeyboard.selectionStart = activeInputForKeyboard.selectionEnd = start + txt.length;
            activeInputForKeyboard.dispatchEvent(new Event('input'));
            activeInputForKeyboard.focus();
            return;
        }

        activeInputForKeyboard.insert(textToInsert);
        activeInputForKeyboard.focus();
        activeInputForKeyboard.dispatchEvent(new Event('input'));
    }

    function deleteBackward() {
        if (!activeInputForKeyboard) return;

        if (activeInputForKeyboard.tagName && activeInputForKeyboard.tagName.toLowerCase() === 'input') {
            const start = activeInputForKeyboard.selectionStart;
            if (start > 0) {
                const text = activeInputForKeyboard.value;
                activeInputForKeyboard.value = text.substring(0, start - 1) + text.substring(activeInputForKeyboard.selectionEnd);
                activeInputForKeyboard.selectionStart = activeInputForKeyboard.selectionEnd = start - 1;
                activeInputForKeyboard.dispatchEvent(new Event('input'));
            }
            activeInputForKeyboard.focus();
            return;
        }

        activeInputForKeyboard.executeCommand('deleteBackward');
        activeInputForKeyboard.dispatchEvent(new Event('input'));
        activeInputForKeyboard.focus();
    }

    // Un solo listener por tecla. preventDefault() en pointerdown conserva el foco
    // del campo activo (cancela el mousedown de compatibilidad, que es quien lo
    // movería) y de paso evita el click sintético: con touchstart+preventDefault
    // Android cancelaba ese click y el handler no llegaba a ejecutarse nunca.
    function bindKey(el, handler) {
        const run = (e) => {
            e.preventDefault();
            handler();
        };
        if (window.PointerEvent) el.addEventListener('pointerdown', run);
        else el.addEventListener('click', run);
    }

    document.querySelectorAll('.math-key[data-insert]').forEach(btn => {
        bindKey(btn, () => {
            const { insert, text } = btn.dataset;
            if (shift) setShift(false);   // un solo uso, como en cualquier teclado de movil
            if (activeLineId === null) {
                createNewLine('math');
                setTimeout(() => insertTextAtCursor(insert, text), 80);
                return;
            }
            insertTextAtCursor(insert, text);
        });
    });

    document.querySelectorAll('.btn-backspace').forEach(btn => bindKey(btn, deleteBackward));

    // --- UI general ---
    btnNewLine.addEventListener('click', () => createNewLine('math'));
    document.getElementById('btn-new-text').addEventListener('click', () => createNewLine('text'));

    btnRenderLine.addEventListener('click', deactivate);

    // Boton atras de Android: sale del modo edicion; solo cierra si no habia nada abierto.
    // Con un listener registrado, Capacitor deja de cerrar la app por su cuenta.
    const capApp = window.Capacitor && window.Capacitor.Plugins && window.Capacitor.Plugins.App;
    if (capApp) {
        capApp.addListener('backButton', () => {
            if (dialogOpen()) return closeDialog(dialogValue(false));
            if (docMenuOpen()) return closeDocMenu();
            if (!deactivate()) capApp.exitApp();
        });
    }

    btnClear.addEventListener('click', async () => {
        if (docs.length > 1) {
            if (!await askConfirm(`¿Borrar el procedimiento «${currentDoc().name}»?`)) return;
            docs = docs.filter(d => d.id !== activeDocId);
            loadDoc(docs[0].id);
            save();
            showToast('Procedimiento borrado');
            return;
        }

        if (await askConfirm('¿Borrar todo el procedimiento?')) {
            linesData = [];
            lineCounter = 1;
            activeLineId = null;
            save();
            showToast('Pizarra limpia');
            createNewLine();
        }
    });

    btnToggleKeyboard.addEventListener('click', () => {
        keyboardCollapsed = !keyboardCollapsed;
        syncKeyboardPanel();
    });

    // El teclado del sistema al abrirse o cerrarse cambia el alto util. visualViewport
    // es el unico aviso fiable en Android; sin esto la linea en edicion queda tapada.
    window.visualViewport?.addEventListener('resize', () => {
        editorArea.querySelector('.line-container.active')?.scrollIntoView({ block: 'center' });
    });

    // [pestana, panel, display]. Una pestana nueva es una fila mas.
    TABS.forEach(([id, tab]) => tab.addEventListener('click', () => {
        panelMode = id;
        syncKeyboardPanel();
    }));

    // Mayusculas: reescribe data-insert y la etiqueta de las teclas de letra.
    let shift = false;

    function setShift(on) {
        shift = on;
        btnShift.classList.toggle('shift-on', on);
        qwertyGrid.querySelectorAll('.math-key[data-insert]').forEach(k => {
            const v = k.dataset.insert;
            if (!isCaseLetter(v)) return;
            k.dataset.insert = on ? v.toUpperCase() : v.toLowerCase();
            k.textContent = k.dataset.insert;
        });
    }

    bindKey(btnShift, () => setShift(!shift));

    // El panel depende del foco, asi que hay que reaccionar a el. focusout dispara
    // antes de que el nuevo elemento lo reciba: se lee al tick siguiente.
    document.addEventListener('focusin', syncKeyboardPanel);
    document.addEventListener('focusout', () => setTimeout(syncKeyboardPanel, 0));

    let toastTimer = null;
    // ms: una ruta hay que alcanzar a leerla; dos segundos no bastan.
    function showToast(msg, ms = 2000) {
        const toast = document.getElementById('toast');
        toast.textContent = msg;
        toast.classList.remove('opacity-0');
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => toast.classList.add('opacity-0'), ms);
    }

    // --- Inicio ---
    customElements.whenDefined('math-field').then(() => {
        if (!load()) createNewLine();
    });
});
