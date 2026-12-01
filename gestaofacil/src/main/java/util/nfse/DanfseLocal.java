package util.nfse;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;

/**
 * Gera o DANFSe (PDF da NFS-e) a partir do XML oficial da nota, conforme a
 * Nota Técnica 008 SE/CGNFS-e v1.02 (14/07/2026). A API de DANFSe da Receita
 * foi suspensa em 03/08/2026 e o emitente passou a ser o responsável pelo PDF.
 *
 * Segue os blocos e títulos do modelo (Anexo I), em uma página A4, com o QR
 * Code de consulta pública. Todos os dados vêm do XML (nada é recalculado).
 */
public final class DanfseLocal {

	private static final String URL_CONSULTA = "https://www.nfse.gov.br/ConsultaPublica/?tpc=1&chave=";
	/** Cinza claro (5%) pedido para cabeçalho, títulos de bloco e campos de destaque. */
	private static final Color CINZA = new Color(242, 242, 242);
	private static final Locale BR = new Locale("pt", "BR");

	private DanfseLocal() {
	}

	/** Endereço de consulta pública da nota (conteúdo do QR Code). */
	public static String urlConsulta(String chave) {
		return URL_CONSULTA + chave;
	}

	/**
	 * @param xmlNfse          XML da NFS-e devolvido pela Receita
	 * @param municipioTomador nome do município do tomador (o XML só traz o código), pode ser null
	 * @param cancelada        marca d'água "CANCELADA"
	 */
	public static byte[] gerar(String xmlNfse, String municipioTomador, boolean cancelada) throws Exception {
		DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
		f.setNamespaceAware(true);
		Document x = f.newDocumentBuilder().parse(new ByteArrayInputStream(xmlNfse.getBytes(StandardCharsets.UTF_8)));
		Element inf = filho(x.getDocumentElement(), "infNFSe");
		Element emit = filho(inf, "emit");
		Element valNfse = filho(inf, "valores");
		Element dps = filho(filho(inf, "DPS"), "infDPS");
		Element prest = filho(dps, "prest");
		Element regTrib = filho(prest, "regTrib");
		Element toma = filho(dps, "toma");
		Element interm = filho(dps, "interm");
		Element serv = filho(dps, "serv");
		Element cServ = filho(serv, "cServ");
		Element valDps = filho(dps, "valores");
		Element trib = filho(valDps, "trib");
		Element tribMun = filho(trib, "tribMun");
		Element tribFed = filho(trib, "tribFed");
		Element pisCofins = filho(tribFed, "piscofins");

		String chave = inf.getAttribute("Id").replaceFirst("^NFS", "");
		boolean producao = "1".equals(t(dps, "tpAmb"));
		Element endEmit = filho(emit, "enderNac");

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		// margens de 0,2 cm, como pede a NT
		com.lowagie.text.Document doc = new com.lowagie.text.Document(PageSize.A4, 8, 8, 8, 8);
		PdfWriter writer = PdfWriter.getInstance(doc, out);
		doc.open();

		BaseFont bf = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
		BaseFont bfb = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
		Fontes fn = new Fontes(bf, bfb);

		// ================= CABEÇALHO =================
		PdfPTable cab = new PdfPTable(new float[] { 4, 10, 5 });
		cab.setWidthPercentage(100);
		PdfPCell logo = new PdfPCell(new Phrase("NFS-e", new Font(bfb, 16, Font.NORMAL, new Color(0, 102, 51))));
		logo.setBackgroundColor(CINZA);
		logo.setVerticalAlignment(com.lowagie.text.Element.ALIGN_MIDDLE);
		logo.setPadding(6);
		cab.addCell(logo);
		PdfPCell meio = new PdfPCell();
		meio.setBackgroundColor(CINZA);
		meio.addElement(centro("DANFSe v2.0", new Font(bfb, 9)));
		meio.addElement(centro("Documento Auxiliar da NFS-e", new Font(bfb, 9)));
		if (!producao) {
			meio.addElement(centro("NFS-e SEM VALIDADE JURÍDICA", new Font(bfb, 9, Font.NORMAL, Color.RED)));
		}
		cab.addCell(meio);
		PdfPCell dir = new PdfPCell();
		dir.setBackgroundColor(CINZA);
		dir.addElement(new Paragraph("Município: " + t(inf, "xLocEmi") + " - " + t(endEmit, "UF"), new Font(bf, 8)));
		dir.addElement(new Paragraph("Ambiente Gerador: " + t(inf, "ambGer"), new Font(bf, 6)));
		dir.addElement(new Paragraph("Tipo de Ambiente: " + t(dps, "tpAmb"), new Font(bf, 6)));
		cab.addCell(dir);
		doc.add(cab);

		// ================= DADOS DA NFS-e + QR CODE =================
		PdfPTable dados = new PdfPTable(new float[] { 15.3f, 5.1f });
		dados.setWidthPercentage(100);
		PdfPTable campos = new PdfPTable(3);
		campoId(campos, "CHAVE DE ACESSO DA NFS-e", chave, fn, 3);
		campoId(campos, "NÚMERO DA NFS-e", t(inf, "nNFSe"), fn, 1);
		campoId(campos, "COMPETÊNCIA DA NFS-e", data(t(dps, "dCompet")), fn, 1);
		campoId(campos, "DATA E HORA DA EMISSÃO DA NFS-e", dataHora(t(inf, "dhProc")), fn, 1);
		campoId(campos, "NÚMERO DA DPS", t(dps, "nDPS"), fn, 1);
		campoId(campos, "SÉRIE DA DPS", t(dps, "serie"), fn, 1);
		campoId(campos, "DATA E HORA DA EMISSÃO DA DPS", dataHora(t(dps, "dhEmi")), fn, 1);
		PdfPCell emitente = celulaId("EMITENTE DA NFS-e", emitente(t(dps, "tpEmit")), fn, 1);
		emitente.setBackgroundColor(CINZA);
		campos.addCell(emitente);
		campoId(campos, "SITUAÇÃO DA NFS-e", cancelada ? "NFS-e Cancelada" : situacao(t(inf, "cStat")), fn, 1);
		campoId(campos, "FINALIDADE", finalidade(t(dps, "finNFSe")), fn, 1);
		PdfPCell cCampos = new PdfPCell(campos);
		cCampos.setPadding(0);
		dados.addCell(cCampos);

		PdfPCell cQr = new PdfPCell();
		cQr.setPadding(3);
		com.lowagie.text.Image qr = qrCode(writer, urlConsulta(chave), 46);
		qr.setAlignment(com.lowagie.text.Image.ALIGN_CENTER);
		qr.setWidthPercentage(0); // mantém o tamanho (sem isso a célula estica o QR)
		cQr.addElement(qr);
		Paragraph legenda = new Paragraph("A autenticidade desta NFS-e pode ser verificada pela leitura deste código"
				+ " QR ou pela consulta da chave de acesso no portal nacional da NFS-e", new Font(bf, 6));
		legenda.setAlignment(com.lowagie.text.Element.ALIGN_CENTER);
		legenda.setLeading(7);
		cQr.addElement(legenda);
		dados.addCell(cQr);
		doc.add(dados);

		// ================= PRESTADOR =================
		PdfPTable p = bloco("PRESTADOR / FORNECEDOR", 4, fn);
		campo(p, "CNPJ / CPF / NIF", documento(t(emit, "CNPJ"), t(emit, "CPF")), fn, 1);
		campo(p, "Indicador Municipal (Inscrição)", vazio(t(prest, "IM")), fn, 1);
		// o DANFSe da Receita mostra telefone/e-mail informados na DPS (prest); emit traz o cadastro antigo
		campo(p, "Telefone", telefone(primeiro(t(prest, "fone"), t(emit, "fone"))), fn, 2);
		campo(p, "Nome / Nome Empresarial", t(emit, "xNome"), fn, 2);
		campo(p, "Município / Sigla UF", t(inf, "xLocEmi") + " / " + t(endEmit, "UF"), fn, 1);
		campo(p, "Código IBGE / CEP", ibge(t(endEmit, "cMun")) + " / " + cep(t(endEmit, "CEP")), fn, 1);
		campo(p, "Endereço", endereco(endEmit), fn, 2);
		campo(p, "E-mail", vazio(primeiro(t(prest, "email"), t(emit, "email"))), fn, 2);
		campo(p, "Simples Nacional na Data de Competência", simples(t(regTrib, "opSimpNac")), fn, 2);
		campo(p, "Regime de Apuração Tributária pelo SN", regime(t(regTrib, "regApTribSN")), fn, 2);
		doc.add(p);

		// ================= TOMADOR / DESTINATÁRIO / INTERMEDIÁRIO =================
		if (toma == null) {
			doc.add(aviso("TOMADOR/ADQUIRENTE DA OPERAÇÃO NÃO IDENTIFICADO NA NFS-e", fn));
		} else {
			Element endT = filho(toma, "end");
			Element endTNac = filho(endT, "endNac");
			String ufToma = endTNac == null ? "" : siglaUf(t(endTNac, "cMun"));
			PdfPTable tt = bloco("TOMADOR / ADQUIRENTE", 4, fn);
			campo(tt, "CNPJ / CPF / NIF", documento(t(toma, "CNPJ"), t(toma, "CPF")), fn, 1);
			campo(tt, "Indicador Municipal (Inscrição)", vazio(t(toma, "IM")), fn, 1);
			campo(tt, "Telefone", telefone(t(toma, "fone")), fn, 2);
			campo(tt, "Nome / Nome Empresarial", t(toma, "xNome"), fn, 2);
			campo(tt, "Município / Sigla UF", endTNac == null ? "-"
					: vazio(municipioTomador) + (ufToma.isEmpty() ? "" : " / " + ufToma), fn, 1);
			campo(tt, "Código IBGE / CEP", endTNac == null ? "-"
					: ibge(t(endTNac, "cMun")) + " / " + cep(t(endTNac, "CEP")), fn, 1);
			campo(tt, "Endereço", endT == null ? "-" : endereco(endT), fn, 2);
			campo(tt, "E-mail", vazio(t(toma, "email")), fn, 2);
			doc.add(tt);
		}
		doc.add(aviso("0".equals(t(dps, "indDest")) ? "O DESTINATÁRIO É O PRÓPRIO TOMADOR/ADQUIRENTE DA OPERAÇÃO"
				: "DESTINATÁRIO DA OPERAÇÃO NÃO IDENTIFICADO NA NFS-e", fn));
		if (interm == null) {
			doc.add(aviso("INTERMEDIÁRIO DA OPERAÇÃO NÃO IDENTIFICADO NA NFS-e", fn));
		}

		// ================= SERVIÇO =================
		String cLocPrest = t(filho(serv, "locPrest"), "cLocPrestacao");
		PdfPTable s = bloco("SERVIÇO PRESTADO", 4, fn);
		campo(s, "Código de Tributação Nacional/Municipal", codTrib(t(cServ, "cTribNac")) + " / "
				+ vazio(t(cServ, "cTribMun")), fn, 1);
		campo(s, "Código da NBS", nbs(t(cServ, "cNBS")), fn, 1);
		campo(s, "Local da Prestação / Sigla UF / País", t(inf, "xLocPrestacao") + " / " + siglaUf(cLocPrest) + " / -",
				fn, 2);
		campo(s, "Descrição do Código de Tributação Nacional", t(inf, "xTribNac"), fn, 4);
		PdfPCell desc = celula("Descrição do Serviço", t(cServ, "xDescServ"), fn, 4);
		desc.setMinimumHeight(45);
		s.addCell(desc);
		doc.add(s);

		// ================= TRIBUTAÇÃO MUNICIPAL =================
		PdfPTable m = bloco("TRIBUTAÇÃO MUNICIPAL (ISSQN)", 4, fn);
		campo(m, "Tipo de Tributação do ISSQN", tributacao(t(tribMun, "tribISSQN")), fn, 2);
		campo(m, "Município / Sigla UF / País de Incidência do ISSQN", t(inf, "xLocIncid") + " / "
				+ siglaUf(t(inf, "cLocIncid")) + " / -", fn, 2);
		campo(m, "BC ISSQN", dinheiro(t(valNfse, "vBC")), fn, 1);
		campo(m, "Alíquota Aplicada", percentual(t(valNfse, "pAliqAplic")), fn, 1);
		campo(m, "Retenção do ISSQN", retencao(t(tribMun, "tpRetISSQN")), fn, 1);
		campo(m, "ISSQN Apurado", dinheiro(t(valNfse, "vISSQN")), fn, 1);
		doc.add(m);

		// ================= TRIBUTAÇÃO FEDERAL =================
		PdfPTable fed = bloco("TRIBUTAÇÃO FEDERAL (EXCETO CBS)", 4, fn);
		campo(fed, "IRRF", dinheiro(t(tribFed, "vRetIRRF")), fn, 2);
		campo(fed, "Contribuição Previdenciária - Retida", dinheiro(t(tribFed, "vRetCP")), fn, 1);
		campo(fed, "Contribuições Sociais - Retidas", dinheiro(t(tribFed, "vRetCSLL")), fn, 1);
		campo(fed, "PIS - Débito Apuração Própria", dinheiro(t(pisCofins, "vPis")), fn, 1);
		campo(fed, "COFINS - Débito Apuração Própria", dinheiro(t(pisCofins, "vCofins")), fn, 1);
		campo(fed, "Descrição Contrib. Sociais - Retidas", pisCofins == null ? "-"
				: retPisCofins(t(pisCofins, "tpRetPisCofins")), fn, 2);
		doc.add(fed);

		// ================= IBS/CBS (reforma tributária; vazio enquanto a nota não tiver o grupo) =================
		PdfPTable ibs = bloco("TRIBUTAÇÃO IBS/CBS", 4, fn);
		campo(ibs, "CST / cClassTrib", "- / -", fn, 2);
		campo(ibs, "Indicador de Operação / Código IBGE Incidência / Município Incidência / Sigla UF", "- / - / - / -", fn, 2);
		campo(ibs, "Exclusões e Reduções da Base de Cálculo", "R$ 0,00", fn, 1);
		campo(ibs, "Base de Cálculo Após Exclusões e Reduções", "-", fn, 1);
		campo(ibs, "Red. Alíquota IBS / Red. Alíquota CBS", "- / - / -", fn, 1);
		campo(ibs, "Alíquota - IBS UF / IBS Mun", "- / -", fn, 1);
		campo(ibs, "Alíq. Efetiva Municipal - IBS", "-", fn, 1);
		campo(ibs, "Valor Apurado Municipal - IBS", "-", fn, 1);
		campo(ibs, "Alíq. Efetiva Estadual - IBS", "-", fn, 1);
		campo(ibs, "Valor Apurado Estadual - IBS", "-", fn, 1);
		campo(ibs, "Valor Total Apurado - IBS", "-", fn, 1);
		campo(ibs, "Alíquota - CBS", "-", fn, 1);
		campo(ibs, "Alíquota Efetiva - CBS", "-", fn, 1);
		campo(ibs, "Valor Total Apurado - CBS", "-", fn, 1);
		doc.add(ibs);

		// ================= VALOR TOTAL =================
		Element descCI = filho(valDps, "vDescCondIncond");
		PdfPTable v = bloco("VALOR TOTAL DA NFS-e", 4, fn);
		campo(v, "Valor da Operação / Serviço", dinheiro(t(filho(valDps, "vServPrest"), "vServ")), fn, 1);
		campo(v, "Desconto Incondicionado", dinheiro(t(descCI, "vDescIncond")), fn, 1);
		campo(v, "Desconto Condicionado", dinheiro(t(descCI, "vDescCond")), fn, 1);
		campo(v, "Total das Retenções (ISSQN / Federais)", dinheiro(t(valNfse, "vTotalRet")), fn, 1);
		campo(v, "Valor Líquido da NFS-e", dinheiro(t(valNfse, "vLiq")), fn, 2);
		campo(v, "Total do IBS/CBS", "R$ 0,00", fn, 1);
		PdfPCell liq = celula("Valor Líquido da NFS-e + IBS/CBS", dinheiro(t(valNfse, "vLiq")), fn, 1);
		liq.setBackgroundColor(CINZA);
		v.addCell(liq);
		doc.add(v);

		// ================= INFORMAÇÕES COMPLEMENTARES =================
		PdfPTable ic = bloco("INFORMAÇÕES COMPLEMENTARES", 1, fn);
		StringBuilder info = new StringBuilder();
		info.append("Totais aproximados dos Tributos cfe. Lei nº 12.741/2012: Federais: -; Estaduais: -; Municipais: -;");
		String compl = t(filho(serv, "infoCompl"), "xInfComp");
		if (!compl.isEmpty()) {
			info.append("\n").append(compl);
		}
		PdfPCell ci = celula("", info.toString(), fn, 1);
		ci.setMinimumHeight(30);
		ic.addCell(ci);
		doc.add(ic);

		// canhoto no rodapé, como no DANFSe da Receita
		PdfContentByte cb = writer.getDirectContent();
		PdfPTable canhoto = new PdfPTable(new float[] { 5, 5, 10 });
		canhoto.setTotalWidth(PageSize.A4.getWidth() - 28);
		PdfPCell c1 = celula("DATA CIENTIFICAÇÃO:", " ", fn, 1);
		c1.setMinimumHeight(28);
		canhoto.addCell(c1);
		canhoto.addCell(celula("IDENTIFICAÇÃO E ASSINATURA", " ", fn, 1));
		canhoto.addCell(celula("Nº NFS-e / CHAVE NFS-e", t(inf, "nNFSe") + " / " + chave, fn, 1));
		canhoto.completeRow();
		float alturaCanhoto = canhoto.getTotalHeight();
		if (writer.getVerticalPosition(true) - 8 > 14 + alturaCanhoto) {
			canhoto.writeSelectedRows(0, -1, 14, 14 + alturaCanhoto, cb);
		} else {
			// descrição longa: o canhoto vai logo depois do conteúdo (pode passar para a página 2)
			canhoto.setWidthPercentage(100);
			canhoto.setSpacingBefore(6);
			doc.add(canhoto);
		}

		// borda da página (1 pt)
		cb.setLineWidth(1f);
		cb.rectangle(6, 6, PageSize.A4.getWidth() - 12, PageSize.A4.getHeight() - 12);
		cb.stroke();

		if (cancelada) {
			PdfContentByte under = writer.getDirectContentUnder();
			PdfGState gs = new PdfGState();
			gs.setFillOpacity(0.18f);
			under.saveState();
			under.setGState(gs);
			under.beginText();
			under.setFontAndSize(bfb, 90);
			under.setColorFill(Color.RED);
			under.showTextAligned(com.lowagie.text.Element.ALIGN_CENTER, "CANCELADA", 300, 420, 45);
			under.endText();
			under.restoreState();
		}

		doc.close();
		return out.toByteArray();
	}

	// ------------------------------------------------------------ QR Code

	/** QR Code vetorial (desenhado com quadrados), nítido em qualquer impressão. */
	private static com.lowagie.text.Image qrCode(PdfWriter writer, String texto, float lado) throws Exception {
		Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
		hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
		hints.put(EncodeHintType.MARGIN, 0);
		BitMatrix bm = new QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, 0, 0, hints);
		int n = bm.getWidth();
		PdfTemplate tp = writer.getDirectContent().createTemplate(lado, lado);
		float modulo = lado / n;
		tp.setColorFill(Color.BLACK);
		for (int y = 0; y < n; y++) {
			for (int xx = 0; xx < n; xx++) {
				if (bm.get(xx, y)) {
					tp.rectangle(xx * modulo, lado - (y + 1) * modulo, modulo, modulo);
				}
			}
		}
		tp.fill();
		return com.lowagie.text.Image.getInstance(tp);
	}

	// ------------------------------------------------------------ layout

	private static final class Fontes {
		final Font rotuloId;
		final Font rotulo;
		final Font valor;
		final Font titulo;

		Fontes(BaseFont bf, BaseFont bfb) {
			rotuloId = new Font(bfb, 7);
			rotulo = new Font(bfb, 6);
			valor = new Font(bf, 7);
			titulo = new Font(bfb, 7);
		}
	}

	private static Paragraph centro(String texto, Font f) {
		Paragraph p = new Paragraph(texto, f);
		p.setAlignment(com.lowagie.text.Element.ALIGN_CENTER);
		return p;
	}

	/** Tabela de um bloco, com a linha de título sombreada. */
	private static PdfPTable bloco(String titulo, int colunas, Fontes fn) {
		PdfPTable tb = new PdfPTable(colunas);
		tb.setWidthPercentage(100);
		PdfPCell c = new PdfPCell(new Phrase(titulo, fn.titulo));
		c.setColspan(colunas);
		c.setBackgroundColor(CINZA);
		c.setPadding(2);
		c.setBorderWidth(0.5f);
		tb.addCell(c);
		return tb;
	}

	private static PdfPTable aviso(String texto, Fontes fn) {
		PdfPTable tb = new PdfPTable(1);
		tb.setWidthPercentage(100);
		PdfPCell c = new PdfPCell(new Phrase(texto, fn.titulo));
		c.setHorizontalAlignment(com.lowagie.text.Element.ALIGN_CENTER);
		c.setBorderWidth(0.5f);
		c.setPadding(3);
		tb.addCell(c);
		return tb;
	}

	private static PdfPCell celula(String rotulo, String valor, Fontes fn, int colspan) {
		PdfPCell c = new PdfPCell();
		c.setColspan(colspan);
		c.setBorderWidth(0.5f);
		c.setPadding(2);
		c.setPaddingBottom(3);
		if (!rotulo.isEmpty()) {
			Paragraph r = new Paragraph(rotulo, fn.rotulo);
			r.setLeading(7);
			c.addElement(r);
		}
		Paragraph p = new Paragraph(valor == null || valor.isEmpty() ? "-" : valor, fn.valor);
		p.setLeading(8.5f);
		c.addElement(p);
		return c;
	}

	private static void campo(PdfPTable tb, String rotulo, String valor, Fontes fn, int colspan) {
		tb.addCell(celula(rotulo, valor, fn, colspan));
	}

	private static PdfPCell celulaId(String rotulo, String valor, Fontes fn, int colspan) {
		PdfPCell c = new PdfPCell();
		c.setColspan(colspan);
		c.setBorderWidth(0.5f);
		c.setPadding(2);
		c.setPaddingBottom(3);
		Paragraph r = new Paragraph(rotulo, fn.rotuloId);
		r.setLeading(8);
		c.addElement(r);
		Paragraph p = new Paragraph(valor == null || valor.isEmpty() ? "-" : valor, fn.valor);
		p.setLeading(8.5f);
		c.addElement(p);
		return c;
	}

	private static void campoId(PdfPTable tb, String rotulo, String valor, Fontes fn, int colspan) {
		tb.addCell(celulaId(rotulo, valor, fn, colspan));
	}

	// ------------------------------------------------------------ XML

	private static Element filho(Element pai, String nome) {
		if (pai == null) {
			return null;
		}
		for (Node n = pai.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof Element && nome.equals(n.getLocalName())) {
				return (Element) n;
			}
		}
		return null;
	}

	private static String t(Element pai, String nome) {
		Element e = filho(pai, nome);
		return e == null ? "" : e.getTextContent().trim();
	}

	// ------------------------------------------------------------ formatação

	static String dinheiro(String v) {
		if (v == null || v.isEmpty()) {
			return "-";
		}
		return "R$ " + new DecimalFormat("#,##0.00", new DecimalFormatSymbols(BR)).format(new BigDecimal(v));
	}

	static String percentual(String v) {
		if (v == null || v.isEmpty()) {
			return "-";
		}
		return new DecimalFormat("#,##0.00", new DecimalFormatSymbols(BR)).format(new BigDecimal(v)) + "%";
	}

	static String data(String v) {
		return v.length() >= 10 ? v.substring(8, 10) + "/" + v.substring(5, 7) + "/" + v.substring(0, 4) : vazio(v);
	}

	static String dataHora(String v) {
		return v.length() >= 19 ? data(v) + " " + v.substring(11, 19) : vazio(v);
	}

	static String documento(String cnpj, String cpf) {
		String d = cnpj != null && !cnpj.isEmpty() ? cnpj : cpf;
		if (d == null || d.isEmpty()) {
			return "-";
		}
		if (d.length() == 14) {
			return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12) + "-"
					+ d.substring(12);
		}
		if (d.length() == 11) {
			return d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
		}
		return d;
	}

	static String cep(String c) {
		return c != null && c.length() == 8 ? c.substring(0, 2) + "." + c.substring(2, 5) + "-" + c.substring(5) : vazio(c);
	}

	static String ibge(String c) {
		return c != null && c.length() == 7 ? c.substring(0, 2) + "." + c.substring(2) : vazio(c);
	}

	static String telefone(String f) {
		if (f == null || f.length() < 10) {
			return vazio(f);
		}
		return "(" + f.substring(0, 2) + ") " + f.substring(2, f.length() - 4) + "-" + f.substring(f.length() - 4);
	}

	static String codTrib(String c) {
		return c != null && c.length() == 6 ? c.substring(0, 2) + "." + c.substring(2, 4) + "." + c.substring(4) : vazio(c);
	}

	static String nbs(String c) {
		return c != null && c.length() == 9
				? c.substring(0, 1) + "." + c.substring(1, 5) + "." + c.substring(5, 7) + "." + c.substring(7)
				: vazio(c);
	}

	/** Sigla da UF pelo código IBGE do município (2 primeiros dígitos). */
	static String siglaUf(String codigoMunicipio) {
		if (codigoMunicipio == null || codigoMunicipio.length() < 2) {
			return "";
		}
		switch (codigoMunicipio.substring(0, 2)) {
		case "11": return "RO";
		case "12": return "AC";
		case "13": return "AM";
		case "14": return "RR";
		case "15": return "PA";
		case "16": return "AP";
		case "17": return "TO";
		case "21": return "MA";
		case "22": return "PI";
		case "23": return "CE";
		case "24": return "RN";
		case "25": return "PB";
		case "26": return "PE";
		case "27": return "AL";
		case "28": return "SE";
		case "29": return "BA";
		case "31": return "MG";
		case "32": return "ES";
		case "33": return "RJ";
		case "35": return "SP";
		case "41": return "PR";
		case "42": return "SC";
		case "43": return "RS";
		case "50": return "MS";
		case "51": return "MT";
		case "52": return "GO";
		case "53": return "DF";
		default: return "";
		}
	}

	private static String endereco(Element end) {
		StringBuilder sb = new StringBuilder(t(end, "xLgr"));
		String nro = t(end, "nro");
		if (!nro.isEmpty()) {
			sb.append(", ").append(nro);
		}
		String cpl = t(end, "xCpl");
		if (!cpl.isEmpty()) {
			sb.append(", ").append(cpl);
		}
		String bairro = t(end, "xBairro");
		if (!bairro.isEmpty()) {
			sb.append(", ").append(bairro);
		}
		return sb.length() == 0 ? "-" : sb.toString();
	}

	private static String primeiro(String a, String b) {
		return a != null && !a.isEmpty() ? a : b;
	}

	private static String vazio(String s) {
		return s == null || s.isEmpty() ? "-" : s;
	}

	private static String emitente(String tp) {
		switch (tp) {
		case "2": return "Tomador";
		case "3": return "Intermediário";
		default: return "Prestador";
		}
	}

	private static String situacao(String cStat) {
		return "100".equals(cStat) ? "NFS-e Gerada" : vazio(cStat);
	}

	private static String finalidade(String f) {
		if (f == null || f.isEmpty()) {
			return "-";
		}
		return "0".equals(f) ? "NFS-e regular" : f;
	}

	private static String simples(String op) {
		switch (op) {
		case "1": return "Não Optante";
		case "2": return "Optante - Microempreendedor Individual (MEI)";
		case "3": return "Optante - Microempresa ou Empresa de Pequeno Porte (ME/EPP)";
		default: return "-";
		}
	}

	private static String regime(String r) {
		switch (r) {
		case "1": return "Regime de apuração dos tributos federais e municipal pelo Simples Nacional";
		case "2": return "Regime de apuração dos tributos federais pelo SN e o ISSQN pela NFS-e conforme legislação municipal";
		case "3": return "Regime de apuração dos tributos federais e municipal pela NFS-e conforme legislação respectiva";
		default: return "-";
		}
	}

	private static String tributacao(String t) {
		switch (t) {
		case "1": return "Operação Tributável";
		case "2": return "Imunidade";
		case "3": return "Exportação de Serviço";
		case "4": return "Não Incidência";
		default: return vazio(t);
		}
	}

	private static String retencao(String r) {
		switch (r) {
		case "1": return "Não Retido";
		case "2": return "Retido pelo Tomador";
		case "3": return "Retido pelo Intermediário";
		default: return vazio(r);
		}
	}

	private static String retPisCofins(String r) {
		return "0".equals(r) ? "0 - PIS/COFINS/CSLL Não Retidos" : vazio(r);
	}
}
