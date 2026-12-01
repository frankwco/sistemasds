package util.nfse;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

/**
 * Gera um PDF no layout do DANFSe a partir do XML oficial da NFS-e devolvido
 * pela Receita. Usado quando o serviço de DANFSe da Receita está fora do ar.
 * Todos os dados vêm do XML da nota (nada é recalculado).
 */
public final class DanfseLocal {

	private static final String NS = NfseNacionalClient.NAMESPACE;
	private static final Color CINZA_TITULO = new Color(230, 236, 240);
	private static final Color CINZA_TEXTO = new Color(96, 110, 120);

	private DanfseLocal() {
	}

	/**
	 * @param xmlNfse                 XML da NFS-e (como devolvido pela Receita)
	 * @param municipioTomador        nome do município do tomador (o XML só traz o código), pode ser null
	 * @param cancelada               marca d'água "CANCELADA"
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
		Element toma = filho(dps, "toma");
		Element serv = filho(dps, "serv");
		Element cServ = filho(serv, "cServ");
		Element valDps = filho(dps, "valores");
		Element trib = filho(valDps, "trib");
		Element tribMun = filho(trib, "tribMun");
		Element pisCofins = filho(filho(trib, "tribFed"), "piscofins");

		String chave = inf.getAttribute("Id").replaceFirst("^NFS", "");
		boolean producao = "1".equals(t(dps, "tpAmb"));

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		com.lowagie.text.Document doc = new com.lowagie.text.Document(PageSize.A4, 28, 28, 28, 28);
		PdfWriter writer = PdfWriter.getInstance(doc, out);
		doc.open();

		BaseFont bf = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
		BaseFont bfb = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
		Font fTitulo = new Font(bfb, 13);
		Font fSub = new Font(bf, 8, Font.NORMAL, CINZA_TEXTO);

		// ---- Cabeçalho
		PdfPTable cab = new PdfPTable(new float[] { 3, 2 });
		cab.setWidthPercentage(100);
		PdfPCell c1 = new PdfPCell();
		c1.setBorder(0);
		c1.addElement(new Paragraph("DANFSe - Documento Auxiliar da NFS-e", fTitulo));
		c1.addElement(new Paragraph("Gerado pelo Gestão Fácil a partir do XML oficial da NFS-e", fSub));
		cab.addCell(c1);
		PdfPCell c2 = new PdfPCell();
		c2.setBorder(0);
		c2.setHorizontalAlignment(com.lowagie.text.Element.ALIGN_RIGHT);
		Paragraph pm = new Paragraph("Município emissor: " + t(inf, "xLocEmi"), new Font(bf, 9));
		pm.setAlignment(com.lowagie.text.Element.ALIGN_RIGHT);
		c2.addElement(pm);
		Paragraph pa = new Paragraph(producao ? "Ambiente: Produção" : "Ambiente: HOMOLOGAÇÃO - SEM VALOR FISCAL",
				new Font(bfb, 9, Font.NORMAL, producao ? Color.BLACK : Color.RED));
		pa.setAlignment(com.lowagie.text.Element.ALIGN_RIGHT);
		c2.addElement(pa);
		cab.addCell(c2);
		doc.add(cab);

		// ---- Identificação
		PdfPTable id = tabela(1);
		campo(id, "CHAVE DE ACESSO DA NFS-e", formatarChave(chave), bf, bfb, 1, 11);
		doc.add(id);
		PdfPTable id2 = tabela(4);
		campo(id2, "NÚMERO DA NFS-e", t(inf, "nNFSe"), bf, bfb);
		campo(id2, "COMPETÊNCIA", data(t(dps, "dCompet")), bf, bfb);
		campo(id2, "DATA/HORA DA NFS-e", dataHora(t(inf, "dhProc")), bf, bfb);
		campo(id2, "SITUAÇÃO", cancelada ? "CANCELADA" : ("100".equals(t(inf, "cStat")) ? "NFS-e Gerada" : t(inf, "cStat")), bf, bfb);
		campo(id2, "NÚMERO DA DPS", t(dps, "nDPS"), bf, bfb);
		campo(id2, "SÉRIE DA DPS", t(dps, "serie"), bf, bfb);
		campo(id2, "DATA/HORA DA DPS", dataHora(t(dps, "dhEmi")), bf, bfb);
		campo(id2, "EMITENTE DA NFS-e", "Prestador", bf, bfb);
		doc.add(id2);

		// ---- Prestador
		titulo(doc, "PRESTADOR / FORNECEDOR", bfb);
		PdfPTable p = tabela(4);
		campo(p, "CNPJ / CPF", documento(t(emit, "CNPJ"), t(emit, "CPF")), bf, bfb);
		campo(p, "INSCRIÇÃO MUNICIPAL", vazio(t(prest, "IM")), bf, bfb);
		campo(p, "TELEFONE", telefone(t(emit, "fone")), bf, bfb);
		campo(p, "E-MAIL", vazio(t(emit, "email")), bf, bfb);
		campo(p, "NOME / NOME EMPRESARIAL", t(emit, "xNome"), bf, bfb, 2, 8);
		Element endE = filho(emit, "enderNac");
		campo(p, "ENDEREÇO", endereco(endE), bf, bfb, 2, 8);
		campo(p, "MUNICÍPIO / UF", t(inf, "xLocEmi") + " / " + t(endE, "UF"), bf, bfb, 2, 8);
		campo(p, "CÓDIGO IBGE / CEP", t(endE, "cMun") + " / " + cep(t(endE, "CEP")), bf, bfb, 2, 8);
		campo(p, "SIMPLES NACIONAL NA COMPETÊNCIA", simples(t(filho(prest, "regTrib"), "opSimpNac")), bf, bfb, 2, 8);
		campo(p, "REGIME DE APURAÇÃO PELO SN", regime(t(filho(prest, "regTrib"), "regApTribSN")), bf, bfb, 2, 8);
		doc.add(p);

		// ---- Tomador
		titulo(doc, "TOMADOR / ADQUIRENTE", bfb);
		PdfPTable tt = tabela(4);
		campo(tt, "CNPJ / CPF", documento(t(toma, "CNPJ"), t(toma, "CPF")), bf, bfb);
		campo(tt, "INSCRIÇÃO MUNICIPAL", vazio(t(toma, "IM")), bf, bfb);
		campo(tt, "NOME / NOME EMPRESARIAL", t(toma, "xNome"), bf, bfb, 2, 8);
		Element endT = filho(toma, "end");
		Element endTNac = filho(endT, "endNac");
		campo(tt, "ENDEREÇO", endT == null ? "-" : endereco(endT), bf, bfb, 2, 8);
		campo(tt, "MUNICÍPIO", endTNac == null ? "-" : (municipioTomador != null ? municipioTomador + " (" : "IBGE ")
				+ t(endTNac, "cMun") + (municipioTomador != null ? ")" : ""), bf, bfb);
		campo(tt, "CEP", endTNac == null ? "-" : cep(t(endTNac, "CEP")), bf, bfb);
		doc.add(tt);

		// ---- Serviço
		titulo(doc, "SERVIÇO PRESTADO", bfb);
		PdfPTable s = tabela(4);
		campo(s, "CÓDIGO DE TRIBUTAÇÃO NACIONAL / MUNICIPAL",
				codTrib(t(cServ, "cTribNac")) + " / " + vazio(t(cServ, "cTribMun")), bf, bfb, 2, 8);
		campo(s, "CÓDIGO DA NBS", nbs(t(cServ, "cNBS")), bf, bfb);
		campo(s, "LOCAL DA PRESTAÇÃO", t(inf, "xLocPrestacao"), bf, bfb);
		campo(s, "DESCRIÇÃO DA TRIBUTAÇÃO NACIONAL", t(inf, "xTribNac"), bf, bfb, 4, 8);
		campo(s, "DESCRIÇÃO DO SERVIÇO", t(cServ, "xDescServ"), bf, bfb, 4, 9);
		doc.add(s);

		// ---- Tributação municipal
		titulo(doc, "TRIBUTAÇÃO MUNICIPAL (ISSQN)", bfb);
		PdfPTable m = tabela(4);
		campo(m, "TIPO DE TRIBUTAÇÃO", tributacao(t(tribMun, "tribISSQN")), bf, bfb);
		campo(m, "MUNICÍPIO DE INCIDÊNCIA", t(inf, "xLocIncid"), bf, bfb);
		campo(m, "RETENÇÃO DO ISSQN", retencao(t(tribMun, "tpRetISSQN")), bf, bfb);
		campo(m, "ALÍQUOTA APLICADA", percentual(t(valNfse, "pAliqAplic")), bf, bfb);
		campo(m, "BASE DE CÁLCULO", dinheiro(t(valNfse, "vBC")), bf, bfb);
		campo(m, "ISSQN APURADO", dinheiro(t(valNfse, "vISSQN")), bf, bfb);
		campo(m, "PIS/COFINS", pisCofins == null ? "-" : ("CST " + t(pisCofins, "CST") + " - "
				+ ("0".equals(t(pisCofins, "tpRetPisCofins")) ? "não retidos" : "retidos")), bf, bfb, 2, 8);
		doc.add(m);

		// ---- Valores
		titulo(doc, "VALORES", bfb);
		PdfPTable v = tabela(3);
		campo(v, "VALOR DO SERVIÇO", dinheiro(t(filho(valDps, "vServPrest"), "vServ")), bf, bfb, 1, 11);
		campo(v, "TOTAL DAS RETENÇÕES", dinheiro(t(valNfse, "vTotalRet")), bf, bfb, 1, 11);
		campo(v, "VALOR LÍQUIDO DA NFS-e", dinheiro(t(valNfse, "vLiq")), bf, bfb, 1, 11);
		doc.add(v);

		// ---- Informações complementares
		titulo(doc, "INFORMAÇÕES COMPLEMENTARES", bfb);
		PdfPTable ic = tabela(1);
		String pSn = t(filho(trib, "totTrib"), "pTotTribSN");
		StringBuilder info = new StringBuilder();
		if (!pSn.isEmpty()) {
			info.append("Valor percentual aproximado do total dos tributos (Simples Nacional): ").append(percentual(pSn));
		}
		String compl = t(filho(serv, "infoCompl"), "xInfComp");
		if (!compl.isEmpty()) {
			info.append(info.length() > 0 ? "\n" : "").append(compl);
		}
		info.append(info.length() > 0 ? "\n" : "").append("A autenticidade desta NFS-e pode ser verificada pela"
				+ " consulta da chave de acesso no portal nacional da NFS-e (www.nfse.gov.br).");
		campo(ic, "", info.toString(), bf, bf, 1, 8);
		doc.add(ic);

		if (cancelada) {
			PdfContentByte cb = writer.getDirectContentUnder();
			PdfGState gs = new PdfGState();
			gs.setFillOpacity(0.18f);
			cb.saveState();
			cb.setGState(gs);
			cb.beginText();
			cb.setFontAndSize(bfb, 90);
			cb.setColorFill(Color.RED);
			cb.showTextAligned(com.lowagie.text.Element.ALIGN_CENTER, "CANCELADA", 300, 420, 45);
			cb.endText();
			cb.restoreState();
		}

		doc.close();
		return out.toByteArray();
	}

	// ------------------------------------------------------------ layout

	private static PdfPTable tabela(int colunas) {
		PdfPTable tb = new PdfPTable(colunas);
		tb.setWidthPercentage(100);
		tb.setSpacingBefore(0);
		return tb;
	}

	private static void titulo(com.lowagie.text.Document doc, String texto, BaseFont bfb) throws Exception {
		PdfPTable tb = tabela(1);
		tb.setSpacingBefore(6);
		PdfPCell c = new PdfPCell(new Phrase(texto, new Font(bfb, 8)));
		c.setBackgroundColor(CINZA_TITULO);
		c.setPadding(3);
		tb.addCell(c);
		doc.add(tb);
	}

	private static void campo(PdfPTable tb, String rotulo, String valor, BaseFont bf, BaseFont bfb) {
		campo(tb, rotulo, valor, bf, bfb, 1, 8);
	}

	private static void campo(PdfPTable tb, String rotulo, String valor, BaseFont bf, BaseFont bfb, int colspan,
			float tamanho) {
		PdfPCell c = new PdfPCell();
		c.setColspan(colspan);
		c.setPadding(3);
		c.setPaddingBottom(5);
		if (!rotulo.isEmpty()) {
			Paragraph r = new Paragraph(rotulo, new Font(bf, 6, Font.NORMAL, CINZA_TEXTO));
			c.addElement(r);
		}
		Paragraph p = new Paragraph(valor == null || valor.isEmpty() ? "-" : valor, new Font(bfb, tamanho));
		p.setLeading(tamanho + 2);
		c.addElement(p);
		tb.addCell(c);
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

	/** Texto de um filho direto (ou vazio). */
	private static String t(Element pai, String nome) {
		Element e = filho(pai, nome);
		return e == null ? "" : e.getTextContent().trim();
	}

	// ------------------------------------------------------------ formatação

	private static final Locale BR = new Locale("pt", "BR");

	static String dinheiro(String v) {
		if (v == null || v.isEmpty()) {
			return "-";
		}
		DecimalFormat df = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(BR));
		return "R$ " + df.format(new BigDecimal(v));
	}

	static String percentual(String v) {
		if (v == null || v.isEmpty()) {
			return "-";
		}
		DecimalFormat df = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(BR));
		return df.format(new BigDecimal(v)) + "%";
	}

	static String data(String v) {
		return v.length() >= 10 ? v.substring(8, 10) + "/" + v.substring(5, 7) + "/" + v.substring(0, 4) : v;
	}

	static String dataHora(String v) {
		return v.length() >= 19 ? data(v) + " " + v.substring(11, 19) : v;
	}

	static String formatarChave(String chave) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < chave.length(); i += 4) {
			sb.append(chave, i, Math.min(i + 4, chave.length())).append(' ');
		}
		return sb.toString().trim();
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
		return c != null && c.length() == 8 ? c.substring(0, 5) + "-" + c.substring(5) : vazio(c);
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
		return sb.toString();
	}

	private static String vazio(String s) {
		return s == null || s.isEmpty() ? "-" : s;
	}

	private static String simples(String op) {
		switch (op) {
		case "1":
			return "Não optante";
		case "2":
			return "Optante - MEI";
		case "3":
			return "Optante - Microempresa ou Empresa de Pequeno Porte (ME/EPP)";
		default:
			return vazio(op);
		}
	}

	private static String regime(String r) {
		switch (r) {
		case "1":
			return "Tributos federais e municipal pelo Simples Nacional";
		case "2":
			return "Federais pelo SN e ISSQN fora do SN";
		case "3":
			return "Federais e municipal fora do SN";
		default:
			return "-";
		}
	}

	private static String tributacao(String t) {
		switch (t) {
		case "1":
			return "Operação Tributável";
		case "2":
			return "Imunidade";
		case "3":
			return "Exportação de serviço";
		case "4":
			return "Não incidência";
		default:
			return vazio(t);
		}
	}

	private static String retencao(String r) {
		switch (r) {
		case "1":
			return "Não Retido";
		case "2":
			return "Retido pelo Tomador";
		case "3":
			return "Retido pelo Intermediário";
		default:
			return vazio(r);
		}
	}
}
