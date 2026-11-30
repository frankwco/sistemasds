package util.nfse;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * Consulta a razão social oficial de um CNPJ na BrasilAPI
 * (brasilapi.com.br), que republica os dados abertos de CNPJ da Receita
 * Federal. Só o CNPJ é enviado. Qualquer falha devolve null: a emissão segue
 * com o nome do cadastro.
 */
public final class ConsultaCnpj {

	private static final String URL_BRASILAPI = "https://brasilapi.com.br/api/cnpj/v1/";
	private static final int TIMEOUT_MS = 8000;

	private ConsultaCnpj() {
	}

	/** Resultado da consulta: razão social, ou o motivo de não ter. */
	public static class Resultado {
		public String razaoSocial;
		/** true = CNPJ não existe na base; false + razaoSocial null = serviço falhou. */
		public boolean naoEncontrado;
		public String erro;
	}

	/** Razão social oficial, ou null se não for CNPJ ou a consulta falhar. */
	public static String razaoSocial(String cnpj) {
		return consultar(cnpj).razaoSocial;
	}

	public static Resultado consultar(String cnpj) {
		Resultado res = new Resultado();
		String doc = NfseNacionalClient.somenteDigitos(cnpj);
		if (doc.length() != 14) {
			res.erro = "não é CNPJ";
			return res;
		}
		HttpURLConnection con = null;
		try {
			con = (HttpURLConnection) new URL(URL_BRASILAPI + doc).openConnection();
			con.setConnectTimeout(TIMEOUT_MS);
			con.setReadTimeout(TIMEOUT_MS);
			con.setRequestProperty("Accept", "application/json");
			con.setRequestProperty("User-Agent", "GestaoFacil-NFSe");
			int status = con.getResponseCode();
			if (status == 404) {
				res.naoEncontrado = true;
				return res;
			}
			if (status != 200) {
				res.erro = "HTTP " + status;
				return res;
			}
			JsonElement el = new JsonParser().parse(ler(con.getInputStream()));
			JsonElement razao = el.isJsonObject() ? el.getAsJsonObject().get("razao_social") : null;
			if (razao == null || razao.isJsonNull() || razao.getAsString().trim().isEmpty()) {
				res.erro = "resposta sem razão social";
				return res;
			}
			res.razaoSocial = razao.getAsString().trim().replaceAll("\\s+", " ");
			return res;
		} catch (Exception e) {
			System.err.println("[NFS-e] Consulta de CNPJ indisponível: " + e.getMessage());
			res.erro = e.getClass().getSimpleName();
			return res;
		} finally {
			if (con != null) {
				con.disconnect();
			}
		}
	}

	/**
	 * Compara ignorando maiúsculas, acentos, pontuação e espaços ("D. SORTI &
	 * SORTI LTDA" = "D SORTI E SORTI LTDA" não, por causa do "E"; mas "Sorti
	 * Ltda." = "SORTI LTDA").
	 */
	public static boolean mesmoNome(String a, String b) {
		return chave(a).equals(chave(b));
	}

	private static String chave(String s) {
		if (s == null) {
			return "";
		}
		String t = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		return t.toUpperCase().replaceAll("[^A-Z0-9]", "");
	}

	private static String ler(InputStream is) throws Exception {
		try {
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			byte[] buf = new byte[4096];
			int n;
			while ((n = is.read(buf)) != -1) {
				bos.write(buf, 0, n);
			}
			return new String(bos.toByteArray(), StandardCharsets.UTF_8);
		} finally {
			is.close();
		}
	}
}
