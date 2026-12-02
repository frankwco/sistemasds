/*
 * Campo monetário dinâmico (R$) para inputs com a classe "gf-moeda".
 *
 *  - ao digitar números eles entram na parte inteira e o ",00" já aparece:
 *      2 -> 2,00   26 -> 26,00   2650 -> 2.650,00
 *  - a vírgula (ou o ponto do teclado numérico) passa a digitar os centavos:
 *      2650 , 5 -> 2.650,50   2650 , 5 7 -> 2.650,57
 *  - Backspace apaga do fim (centavos, depois a parte inteira); Delete limpa.
 *  - colar um valor ("2.650,57", "2650.57", "R$ 2.650") também funciona.
 *
 * Usa delegação de eventos no document, então continua funcionando depois de
 * atualizações por ajax. O valor enviado ao servidor fica no formato
 * "2.650,57" (use f:convertNumber pattern="#,##0.00" locale="pt_BR").
 */
(function() {
	if (window.gfMoedaIniciado) {
		return;
	}
	window.gfMoedaIniciado = true;

	function ehMoeda(el) {
		return el && el.tagName === 'INPUT' && (' ' + el.className + ' ').indexOf(' gf-moeda ') >= 0;
	}

	function milhar(inteiro) {
		return inteiro.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
	}

	/** Lê o texto do campo e monta o estado {int, dec, modo}. */
	function ler(texto) {
		texto = (texto || '').replace(/[^\d,.]/g, '');
		var p = texto.lastIndexOf(','), sep = p;
		if (sep < 0) {
			// sem vírgula: um ponto seguido de 1 ou 2 dígitos no fim é separador decimal (2650.5)
			var m = /\.(\d{1,2})$/.exec(texto);
			sep = m ? texto.length - m[0].length : -1;
		}
		var inteiro = sep < 0 ? texto : texto.substring(0, sep);
		var dec = sep < 0 ? '' : texto.substring(sep + 1);
		inteiro = inteiro.replace(/\D/g, '').replace(/^0+/, '');
		dec = dec.replace(/\D/g, '').substring(0, 2).replace(/0+$/, '');
		return { int: inteiro, dec: dec, modo: 'int' };
	}

	function texto(s) {
		if (s.int === '' && s.dec === '' && s.modo === 'int' && !s.digitou) {
			return '';
		}
		var d = (s.dec + '00').substring(0, 2);
		return milhar(s.int === '' ? '0' : s.int) + ',' + d;
	}

	function cursor(el, s) {
		var v = el.value, virg = v.indexOf(',');
		if (virg < 0) {
			return;
		}
		var pos = s.modo === 'dec' ? virg + 1 + s.dec.length : virg;
		try {
			el.setSelectionRange(pos, pos);
		} catch (e) {
		}
	}

	function aplicar(el, s) {
		el.gfEstado = s;
		el.value = texto(s);
		cursor(el, s);
	}

	function estado(el) {
		if (!el.gfEstado) {
			el.gfEstado = ler(el.value);
		}
		return el.gfEstado;
	}

	function tudoSelecionado(el) {
		try {
			return el.value.length > 0 && el.selectionStart === 0 && el.selectionEnd === el.value.length;
		} catch (e) {
			return false;
		}
	}

	document.addEventListener('focusin', function(ev) {
		var el = ev.target;
		if (!ehMoeda(el)) {
			return;
		}
		el.gfEstado = ler(el.value);
		if (el.value !== '') {
			el.value = texto(el.gfEstado);
		}
	});

	var VAZIO = function() {
		return { int: '', dec: '', modo: 'int' };
	};

	/**
	 * Aplica uma tecla ao estado. Devolve o novo estado, ou null quando a tecla
	 * não é tratada aqui (Tab, setas, Enter...). Caracteres inválidos devolvem o
	 * estado sem mudança (são ignorados).
	 */
	function tecla(s, k) {
		if (/^\d$/.test(k)) {
			if (s.modo === 'dec') {
				if (s.dec.length < 2) {
					s.dec += k;
				}
			} else if (s.int.length < 13) {
				s.int = (s.int + k).replace(/^0+/, '');
			}
			s.digitou = true;
		} else if (k === ',' || k === '.' || k === 'Decimal') {
			s.modo = 'dec';
			s.dec = '';
			s.digitou = true;
		} else if (k === 'Backspace') {
			if (s.modo === 'dec' && s.dec.length > 0) {
				s.dec = s.dec.substring(0, s.dec.length - 1);
			} else if (s.modo === 'dec') {
				s.modo = 'int';
			} else {
				s.int = s.int.substring(0, s.int.length - 1);
				if (s.int === '') {
					s.dec = '';
					s.digitou = false;
				}
			}
		} else if (k === 'Delete') {
			s = VAZIO();
		} else if (k.length !== 1) {
			return null;
		}
		return s;
	}

	function apagaTudo(k) {
		return /^\d$/.test(k) || k === ',' || k === '.' || k === 'Decimal' || k === 'Backspace' || k === 'Delete';
	}

	document.addEventListener('keydown', function(ev) {
		var el = ev.target;
		if (!ehMoeda(el) || ev.ctrlKey || ev.metaKey || ev.altKey || ev.isComposing) {
			return;
		}
		var k = ev.key;
		if (!k || k === 'Unidentified' || k === 'Process') {
			return; // teclado virtual: tratado no evento input
		}
		var s = estado(el);
		if (tudoSelecionado(el) && apagaTudo(k)) {
			s = VAZIO();
		}
		var r = tecla(s, k);
		if (r === null) {
			return;
		}
		ev.preventDefault();
		aplicar(el, r);
	});

	// texto todo selecionado e algo digitado por cima: começa do zero
	document.addEventListener('beforeinput', function(ev) {
		var el = ev.target;
		if (ehMoeda(el) && tudoSelecionado(el)) {
			el.gfEstado = VAZIO();
		}
	});

	// texto inserido sem keydown utilizável (celular, ditado, alguns teclados):
	// aplica os caracteres digitados sobre o estado anterior
	document.addEventListener('input', function(ev) {
		var el = ev.target;
		if (!ehMoeda(el)) {
			return;
		}
		var s = el.gfEstado || VAZIO();
		var tipo = ev.inputType || '';
		if (tipo === 'insertText' && ev.data != null) {
			for (var i = 0; i < ev.data.length; i++) {
				s = tecla(s, ev.data.charAt(i)) || s;
			}
		} else if (tipo === 'deleteContentBackward') {
			s = tecla(s, 'Backspace');
		} else if (tipo.indexOf('delete') === 0) {
			s = VAZIO();
		} else {
			s = ler(el.value);
			s.digitou = el.value !== '';
		}
		aplicar(el, s);
	});

	document.addEventListener('paste', function(ev) {
		var el = ev.target;
		if (!ehMoeda(el)) {
			return;
		}
		var dados = (ev.clipboardData || window.clipboardData);
		if (!dados) {
			return;
		}
		ev.preventDefault();
		var s = ler(dados.getData('text'));
		s.digitou = true;
		aplicar(el, s);
	});

	document.addEventListener('focusout', function(ev) {
		var el = ev.target;
		if (!ehMoeda(el)) {
			return;
		}
		var s = estado(el);
		if (s.int === '' && s.dec === '') {
			el.value = '';
		} else {
			s.modo = 'int';
			el.value = texto(s);
		}
		el.gfEstado = null;
	});
})();
