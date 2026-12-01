package base.service;

import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

import javax.inject.Inject;

import base.modelo.Cidade;
import base.modelo.Cliente;
import base.modelo.NfseAliquotaMensal;
import base.modelo.NfseConfiguracao;
import base.modelo.NotaFiscalServico;
import util.nfse.CriptografiaSenhaCertificado;
import util.nfse.NfseNacionalClient;
import util.nfse.NfseNacionalClient.DadosDps;
import util.nfse.NfseNacionalClient.NfseException;
import util.nfse.NfseNacionalClient.NfseFalhaComunicacaoException;
import util.nfse.NfseNacionalClient.RetornoEvento;
import util.nfse.NfseNacionalClient.RetornoNfse;

/**
 * Orquestra a emissão da NFS-e: reserva o número da DPS, monta e assina o XML,
 * grava a tentativa e envia para a Sefin Nacional, atualizando a situação
 * conforme o retorno.
 */
public class NfseEmissaoService implements Serializable {

	private static final long serialVersionUID = 1L;

	@Inject
	private NfseService nfseService;

	/**
	 * Emite a nota. Em caso de rejeição, a nota fica gravada como REJEITADA com
	 * as mensagens da Sefin; em caso de falha de comunicação, fica PENDENTE (e
	 * pode ser consultada depois com {@link #consultarSituacao}).
	 */
	public NotaFiscalServico emitir(NotaFiscalServico nota) throws NfseException {
		if (nota.getRetencaoIssqn() == null) {
			throw new NfseException("Informe se o ISS é retido ou não.");
		}
		NfseConfiguracao cfg = nfseService.carregarConfiguracao();
		NfseNacionalClient client = criarCliente(cfg);

		// valida/monta antes de consumir um número de DPS
		DadosDps dados = montarDados(cfg, nota, 1);
		NfseNacionalClient.montarDps(dados);

		long numero = nfseService.reservarNumeroDps();
		dados = montarDados(cfg, nota, numero);
		String xml = client.assinar(NfseNacionalClient.montarDps(dados));

		nota.setAmbiente(cfg.getAmbiente());
		nota.setSerieDps(cfg.getSerieDps());
		nota.setNumeroDps(numero);
		nota.setIdDps(NfseNacionalClient.gerarIdDps(cfg.getCodigoMunicipioEmissor(), cfg.getCnpjPrestador(),
				cfg.getSerieDps(), numero));
		nota.setDataEmissao(new Date());
		nota.setXmlDps(xml);
		nota.setSituacao(NotaFiscalServico.SITUACAO_PENDENTE);
		nota.setMensagemRetorno("Enviando para a Sefin Nacional...");
		nota = nfseService.salvarNota(nota);

		RetornoNfse ret;
		try {
			ret = client.emitir(xml);
		} catch (NfseFalhaComunicacaoException e) {
			nota.setMensagemRetorno(e.getMessage()
					+ " Use \"Consultar situação\" para verificar se a nota foi gerada.");
			nfseService.salvarNota(nota);
			throw e;
		}
		aplicarRetorno(nota, ret);
		return nfseService.salvarNota(nota);
	}

	/** Consulta na Sefin se a DPS de uma nota pendente gerou NFS-e. */
	public NotaFiscalServico consultarSituacao(NotaFiscalServico nota) throws NfseException {
		NfseConfiguracao cfg = nfseService.carregarConfiguracao();
		NfseNacionalClient client = criarCliente(cfg);
		RetornoNfse ret = nota.getChaveAcesso() != null ? client.consultarPorChave(nota.getChaveAcesso())
				: client.consultarPorDps(nota.getIdDps());
		if (ret.naoEncontrada && NotaFiscalServico.SITUACAO_PENDENTE.equals(nota.getSituacao())) {
			nota.setSituacao(NotaFiscalServico.SITUACAO_REJEITADA);
			nota.setMensagemRetorno("Nenhuma NFS-e foi gerada para esta DPS. Pode emitir novamente.");
		} else if (ret.sucesso) {
			aplicarRetorno(nota, ret);
		} else {
			throw new NfseException("Consulta não concluída: " + ret.mensagensTexto());
		}
		return nfseService.salvarNota(nota);
	}

	/**
	 * Cancela a NFS-e na Sefin Nacional (evento 101101). Se a Sefin recusar
	 * (prazo do município vencido, nota já cancelada etc.), a nota continua
	 * EMITIDA e a mensagem da Sefin é devolvida na exceção.
	 */
	public NotaFiscalServico cancelar(NotaFiscalServico nota, int motivo, String justificativa, String usuario)
			throws NfseException {
		if (!nota.isEmitida() || nota.getChaveAcesso() == null) {
			throw new NfseException("Só é possível cancelar uma NFS-e emitida.");
		}
		NfseConfiguracao cfg = nfseService.carregarConfiguracao();
		if (nota.getAmbiente() != null && !nota.getAmbiente().equals(cfg.getAmbiente())) {
			throw new NfseException("Esta nota foi emitida em outro ambiente (" + (nota.getAmbiente() == 1 ? "produção"
					: "testes") + "). Troque o ambiente na Configuração NFS-e para cancelá-la.");
		}
		NfseNacionalClient client = criarCliente(cfg);
		String xml = client.assinar(NfseNacionalClient.montarPedidoCancelamento(cfg.getAmbiente(),
				cfg.getCnpjPrestador(), nota.getChaveAcesso(), motivo, justificativa,
				new Date(System.currentTimeMillis() - 60000)));

		RetornoEvento ret = client.registrarEvento(nota.getChaveAcesso(), xml);
		if (!ret.sucesso) {
			// pode já ter sido cancelada antes (ex.: pelo portal ou numa tentativa com timeout)
			RetornoEvento existente = client.consultarCancelamento(nota.getChaveAcesso());
			if (!existente.sucesso) {
				throw new NfseException("Cancelamento recusado pela Sefin Nacional: " + ret.mensagensTexto());
			}
			ret = existente;
		}
		nota.setSituacao(NotaFiscalServico.SITUACAO_CANCELADA);
		nota.setDataCancelamento(new Date());
		nota.setMotivoCancelamento(motivo);
		nota.setJustificativaCancelamento(justificativa == null ? null : justificativa.trim());
		nota.setUsuarioCancelamento(usuario);
		nota.setXmlEventoCancelamento(ret.xmlEvento != null ? ret.xmlEvento : xml);
		StringBuilder msg = new StringBuilder(nota.getMensagemRetorno() == null ? "" : nota.getMensagemRetorno());
		msg.append("\nNFS-e cancelada (").append(nota.getMotivoCancelamentoDescricao()).append(").");
		for (String alerta : ret.alertas) {
			msg.append("\nAlerta: ").append(alerta);
		}
		nota.setMensagemRetorno(msg.toString().trim());
		return nfseService.salvarNota(nota);
	}

	/** PDF da nota e de onde ele veio. */
	public static class PdfNota implements java.io.Serializable {
		private static final long serialVersionUID = 1L;
		public byte[] conteudo;
		/** true = gerado pelo sistema a partir do XML (o da Receita não veio). */
		public boolean geradoPeloSistema;
		public String motivo;
	}

	/**
	 * Gera o DANFSe a partir do XML oficial da nota (NT 008/2026: a API de
	 * DANFSe da Receita foi suspensa em 03/08/2026 e o PDF passou a ser
	 * responsabilidade do emitente). Só tenta a API se a nota não tiver XML.
	 */
	public PdfNota obterPdf(NotaFiscalServico nota) throws NfseException {
		PdfNota pdf = new PdfNota();
		if (nota.getXmlNfse() == null || nota.getXmlNfse().isEmpty()) {
			pdf.conteudo = baixarDanfse(nota);
			return pdf;
		}
		try {
			String municipio = nota.getCliente() != null && nota.getCliente().getCidade() != null
					? nota.getCliente().getCidade().getNome() : null;
			pdf.conteudo = util.nfse.DanfseLocal.gerar(nota.getXmlNfse(), municipio, nota.isCancelada());
			pdf.geradoPeloSistema = true;
			return pdf;
		} catch (Exception ex) {
			throw new NfseException("Não foi possível gerar o PDF a partir do XML da nota: " + ex.getMessage(), ex);
		}
	}

	public byte[] baixarDanfse(NotaFiscalServico nota) throws NfseException {
		if (nota.getChaveAcesso() == null) {
			throw new NfseException("Esta nota não possui chave de acesso (não foi emitida).");
		}
		NfseConfiguracao cfg = nfseService.carregarConfiguracao();
		return criarCliente(cfg).baixarDanfse(nota.getChaveAcesso());
	}

	/** Testa se o certificado abre com a senha informada; devolve o titular. */
	public String testarCertificado(NfseConfiguracao cfg) throws NfseException {
		NfseNacionalClient client = criarCliente(cfg);
		StringBuilder sb = new StringBuilder(descrever(client, cfg));
		String cMun = cfg.getCodigoMunicipioEmissor();
		if (cMun == null || !cMun.matches("\\d{7}")) {
			sb.append(" | Acesso à Receita não testado: preencha o código IBGE do município.");
			return sb.toString();
		}
		// consulta somente leitura (parâmetros do município) em cada endereço:
		// ajuda a separar "certificado recusado" de "empresa sem acesso ao
		// ambiente de testes" ou "endereço da API diferente"
		boolean algumOk = false;
		boolean configuradoOk = false;
		boolean producaoOk = false;
		boolean testesOk = false;
		sb.append(" | Acesso à Receita (consulta, nada é emitido):");
		for (String[] end : NfseNacionalClient.enderecosDiagnostico()) {
			String erro = client.testarAcessoEm(end[1], cMun);
			sb.append(" ").append(end[0]).append(" = ").append(erro == null ? "OK" : "recusado").append(";");
			algumOk |= erro == null;
			boolean ehProducao = end[0].startsWith("Produção");
			if (erro == null) {
				if (ehProducao) {
					producaoOk = true;
				} else {
					testesOk = true;
				}
			}
			if (erro == null && ehProducao == cfg.isProducao() && (ehProducao || end[0].contains("/API/"))) {
				configuradoOk = true;
			}
		}
		if (!configuradoOk) {
			String conclusao;
			if (producaoOk && !testesOk) {
				conclusao = " A Produção aceita este certificado, mas o servidor de TESTES da Receita o recusa já na"
						+ " conexão, antes de consultar o cadastro da empresa. A causa está no lado da Receita e não"
						+ " foi identificada; informe este texto ao suporte da NFS-e Nacional.";
			} else if (algumOk) {
				conclusao = " O certificado foi aceito em outro endereço: me envie este texto.";
			} else {
				conclusao = " Todos recusaram o certificado.";
			}
			throw new NfseException(sb + conclusao);
		}
		return sb.toString();
	}

	/** Dados do certificado sem acessar a internet (usado ao abrir a tela). */
	public String descreverCertificado(NfseConfiguracao cfg) throws NfseException {
		return descrever(criarCliente(cfg), cfg);
	}

	private String descrever(NfseNacionalClient client, NfseConfiguracao cfg) {
		SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy");
		java.security.cert.X509Certificate c = client.getCertificado();
		StringBuilder sb = new StringBuilder();
		sb.append(nomeComum(c.getSubjectX500Principal().getName())).append(" - válido até ")
				.append(sdf.format(c.getNotAfter()));
		String cnpjCert = NfseNacionalClient.somenteDigitos(nomeComum(c.getSubjectX500Principal().getName()));
		String cnpjCfg = NfseNacionalClient.somenteDigitos(cfg.getCnpjPrestador());
		if (cnpjCert.length() >= 14 && !cnpjCfg.isEmpty()
				&& !cnpjCert.substring(cnpjCert.length() - 14).equals(cnpjCfg)) {
			sb.append(" | ATENÇÃO: o CNPJ do certificado (").append(cnpjCert.substring(cnpjCert.length() - 14))
					.append(") é diferente do CNPJ da configuração (").append(cnpjCfg).append(")");
		}
		sb.append(" | Cadeia: ").append(client.descreverCadeia());
		if (client.isCadeiaCompletadaAutomaticamente()) {
			sb.append(" (ACs intermediárias completadas pelo sistema)");
		}
		if (!client.isCadeiaIcpBrasil()) {
			sb.append(" | ATENÇÃO: não foi possível ligar o certificado à raiz ICP-Brasil");
		}
		return sb.toString();
	}

	private static String nomeComum(String dn) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("CN=([^,]+)").matcher(dn);
		return m.find() ? m.group(1) : dn;
	}

	private void aplicarRetorno(NotaFiscalServico nota, RetornoNfse ret) {
		if (ret.sucesso) {
			nota.setSituacao(NotaFiscalServico.SITUACAO_EMITIDA);
			nota.setChaveAcesso(ret.chaveAcesso);
			if (ret.xmlNfse != null) {
				nota.setXmlNfse(ret.xmlNfse);
			}
			if (ret.numeroNfse != null) {
				nota.setNumeroNfse(ret.numeroNfse);
			}
			StringBuilder msg = new StringBuilder("NFS-e emitida com sucesso.");
			for (String alerta : ret.alertas) {
				msg.append("\nAlerta: ").append(alerta);
			}
			nota.setMensagemRetorno(msg.toString());
		} else {
			nota.setSituacao(NotaFiscalServico.SITUACAO_REJEITADA);
			nota.setMensagemRetorno(ret.mensagensTexto());
		}
	}

	private NfseNacionalClient criarCliente(NfseConfiguracao cfg) throws NfseException {
		String senha = CriptografiaSenhaCertificado.descriptografar(cfg.getSenhaCertificado());
		byte[] pfx = CriptografiaSenhaCertificado.descriptografar(cfg.getCertificado());
		return new NfseNacionalClient(pfx, senha, cfg.isProducao(),
				cfg.getAlgoritmoAssinatura());
	}

	private DadosDps montarDados(NfseConfiguracao cfg, NotaFiscalServico nota, long numero) {
		DadosDps d = new DadosDps();
		d.ambiente = cfg.getAmbiente() == null ? NfseConfiguracao.AMBIENTE_HOMOLOGACAO : cfg.getAmbiente();
		// um minuto antes, para não ser recusada por "data de emissão no futuro"
		// caso o relógio do servidor esteja um pouco adiantado
		d.dataHoraEmissao = new Date(System.currentTimeMillis() - 60000);
		d.competencia = nota.getCompetencia();
		d.serie = cfg.getSerieDps();
		d.numero = numero;
		d.codigoMunicipioEmissor = cfg.getCodigoMunicipioEmissor();

		d.cnpjPrestador = cfg.getCnpjPrestador();
		d.inscricaoMunicipalPrestador = cfg.getInscricaoMunicipal();
		d.telefonePrestador = cfg.getTelefonePrestador();
		d.emailPrestador = cfg.getEmailPrestador();
		d.opcaoSimplesNacional = valor(cfg.getOpcaoSimplesNacional(), 1);
		d.regimeApuracaoSimplesNacional = cfg.getRegimeApuracaoSimplesNacional();
		d.regimeEspecialTributacao = valor(cfg.getRegimeEspecialTributacao(), 0);

		Cliente c = nota.getCliente();
		if (c != null) {
			d.tomadorCpfCnpj = c.getCpfCnpj();
			d.tomadorNome = nota.getNomeTomadorEfetivo();
			d.tomadorCodigoMunicipio = c.getCidade() != null ? c.getCidade().getCodigoIbge() : null;
			d.tomadorCep = c.getCep();
			d.tomadorLogradouro = c.getEndereco();
			d.tomadorNumero = c.getNumero();
			d.tomadorComplemento = c.getComplemento();
			d.tomadorBairro = c.getBairro();
			// telefone e e-mail do tomador não vão, igual às notas do Emissor Nacional
		}

		d.codigoMunicipioPrestacao = nota.getCodigoMunicipioPrestacao();
		d.codigoTributacaoNacional = nota.getCodigoTributacaoNacional();
		d.codigoTributacaoMunicipal = nota.getCodigoTributacaoMunicipal();
		d.codigoNbs = cfg.getCodigoNbs();
		d.descricaoServico = nota.getDescricaoServico();
		d.informacoesComplementares = cfg.getInformacoesComplementares();

		d.valorServico = nota.getValor();
		d.tributacaoIssqn = valor(cfg.getTributacaoIssqn(), 1);
		d.retencaoIssqn = nota.getRetencaoIssqn() == null ? 0 : nota.getRetencaoIssqn();
		d.aliquotaIss = nota.getAliquotaIss();
		d.percentualTributosSimples = nota.getPercentualTributosSimples();
		return d;
	}

	/** Preenche uma nota nova com os padrões da configuração. */
	public NotaFiscalServico novaNota(Cliente cliente, Double valor) {
		Calendar anterior = Calendar.getInstance();
		anterior.set(Calendar.DAY_OF_MONTH, 1);
		anterior.add(Calendar.MONTH, -1);
		return novaNota(cliente, valor, anterior.get(Calendar.MONTH) + 1, anterior.get(Calendar.YEAR), null);
	}

	/**
	 * A competência é o dia da emissão (como no Emissor Nacional); o mês do
	 * serviço prestado aparece só na descrição.
	 */
	public NotaFiscalServico novaNota(Cliente cliente, Double valor, Integer mesReferencia, Integer anoReferencia,
			Date dataBoleto) {
		NfseConfiguracao cfg = nfseService.carregarConfiguracao();
		NotaFiscalServico n = new NotaFiscalServico();
		n.setCliente(cliente);
		n.setCompetencia(new Date());
		n.setMesReferencia(mesReferencia);
		n.setAnoReferencia(anoReferencia);
		n.setDataBoleto(dataBoleto);
		n.setValor(valor == null ? 0. : valor);
		n.setCodigoTributacaoNacional(cfg.getCodigoTributacaoNacional());
		n.setCodigoTributacaoMunicipal(cfg.getCodigoTributacaoMunicipal());
		n.setRetencaoIssqn(null); // o usuário precisa escolher em cada nota se o ISS é retido
		n.setAliquotaIss(cfg.getAliquotaIss());
		aplicarAliquotasDoMes(n);
		atualizarPadroesCliente(n);
		return n;
	}

	/**
	 * Preenche as alíquotas do mês da competência. Sem cadastro para o mês, deixa
	 * em branco (nunca reaproveita outro mês).
	 */
	public void aplicarAliquotasDoMes(NotaFiscalServico n) {
		NfseAliquotaMensal a = null;
		if (n.getCompetencia() != null) {
			Calendar cal = Calendar.getInstance();
			cal.setTime(n.getCompetencia());
			a = nfseService.buscarAliquota(cal.get(Calendar.MONTH) + 1, cal.get(Calendar.YEAR));
		}
		n.setPercentualTributosSimples(a == null ? null : a.getPercentualSimples());
	}

	/** Recalcula descrição e local de prestação quando cliente/competência mudam. */
	public void atualizarPadroesCliente(NotaFiscalServico n) {
		NfseConfiguracao cfg = nfseService.carregarConfiguracao();
		definirLocalPrestacao(n);
		regerarDescricao(n, cfg.getDescricaoServicoPadrao());
	}

	/** Cidades dos pontos de coleta que entram na nota. */
	public java.util.List<Cidade> cidadesPrestacao(NotaFiscalServico n) {
		if (n.getCliente() == null) {
			return new java.util.ArrayList<>();
		}
		return nfseService.listarCidadesPontos(n.getCliente().getId(),
				n.getFechamentoMes() == null ? null : n.getFechamentoMes().getId());
	}

	/**
	 * No 07.09.01 o ISS é do município da prestação, que é o do ponto de coleta
	 * (não o do cliente nem o da empresa). Só preenche quando há uma única cidade
	 * com código IBGE; nos outros casos fica em branco para o usuário escolher.
	 */
	public void definirLocalPrestacao(NotaFiscalServico n) {
		java.util.Set<String> codigos = new java.util.HashSet<>();
		for (Cidade c : cidadesPrestacao(n)) {
			codigos.add(c.getCodigoIbge() == null ? "" : c.getCodigoIbge().trim());
		}
		String unico = codigos.size() == 1 ? codigos.iterator().next() : "";
		n.setCodigoMunicipioPrestacao(unico.isEmpty() ? null : unico);
	}

	/** Refaz só a descrição (mês de referência ou boleto mudou). */
	/** Botão de modelo: troca a descrição pelo texto do modelo escolhido. */
	public void aplicarModeloDescricao(NotaFiscalServico n, String texto) {
		String nova = aplicarModelo(texto, n);
		n.setDescricaoServico(nova);
		n.setDescricaoGerada(nova);
		n.setModeloDescricao(texto);
	}

	public void atualizarDescricao(NotaFiscalServico n) {
		regerarDescricao(n, nfseService.carregarConfiguracao().getDescricaoServicoPadrao());
	}

	/**
	 * Aplica o modelo só se o usuário não reescreveu a descrição (cada nota pode
	 * ter um texto próprio: contrato, kg x preço, dados bancários...).
	 */
	private void regerarDescricao(NotaFiscalServico n, String modelo) {
		String atual = n.getDescricaoServico();
		boolean editada = atual != null && !atual.trim().isEmpty() && !atual.equals(n.getDescricaoGerada());
		if (editada) {
			return;
		}
		String nova = aplicarModelo(n.getModeloDescricao() != null ? n.getModeloDescricao() : modelo, n);
		n.setDescricaoServico(nova);
		n.setDescricaoGerada(nova);
	}

	private String aplicarModelo(String modelo, NotaFiscalServico n) {
		if (modelo == null) {
			return "";
		}
		Integer mes = n.getMesReferencia();
		if (mes != null && mes >= 1 && mes <= 12 && n.getAnoReferencia() != null) {
			Calendar cal = Calendar.getInstance();
			cal.clear();
			cal.set(n.getAnoReferencia(), mes - 1, 1);
			Locale ptBr = new Locale("pt", "BR");
			modelo = modelo.replace("{MES_NOME}", new SimpleDateFormat("MMMM", ptBr).format(cal.getTime()).toUpperCase(ptBr))
					.replace("{MES}", String.format("%02d", mes)).replace("{ANO}", String.valueOf(n.getAnoReferencia()));
		}
		if (n.getDataBoleto() != null) {
			modelo = modelo.replace("{BOLETO}", new SimpleDateFormat("dd/MM/yyyy").format(n.getDataBoleto()));
		}
		String cliente = n.getCliente() == null || n.getCliente().getNomeRazaoSocial() == null ? ""
				: n.getCliente().getNomeRazaoSocial();
		return modelo.replace("{CLIENTE}", cliente);
	}

	private static int valor(Integer v, int padrao) {
		return v == null ? padrao : v;
	}
}
