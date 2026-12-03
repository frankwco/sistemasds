package base.controle;

import java.io.ByteArrayInputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import javax.annotation.PostConstruct;
import javax.faces.context.FacesContext;
import javax.faces.model.SelectItem;
import javax.faces.view.ViewScoped;
import javax.inject.Inject;
import javax.inject.Named;

import org.primefaces.PrimeFaces;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import base.modelo.Cidade;
import base.modelo.ContasReceberParcelas;
import base.modelo.Cliente;
import base.modelo.FechamentoMes;
import base.modelo.NfseConfiguracao;
import base.modelo.NfseModeloDescricao;
import base.modelo.NotaFiscalServico;
import base.service.ContasReceberParcelasService;
import base.service.FechamentoMesService;
import base.service.NfseEmissaoService;
import base.service.NfseService;
import dao.GenericDAO;
import util.ExibirMensagem;
import util.nfse.NfseNacionalClient.NfseException;
import util.nfse.NfseNacionalClient.NfseFalhaComunicacaoException;

/** Tela de emissão e consulta de NFS-e (Sistema Nacional NFS-e). */
@ViewScoped
@Named("nfseMB")
public class NfseMB implements Serializable {

	private static final long serialVersionUID = 1L;

	@Inject
	private NfseService nfseService;

	@Inject
	private NfseEmissaoService nfseEmissaoService;

	@Inject
	private GenericDAO<Cliente> daoCliente;

	@Inject
	private GenericDAO<FechamentoMes> daoFechamento;

	@Inject
	private FechamentoMesService fechamentoMesService;

	@Inject
	private ContasReceberParcelasService contasReceberParcelasService;

	/** Tela de Fechamento do Mês (sessão): traz os descontos/observações digitados no diálogo de faturamento. */
	@Inject
	private FechamentoMesMB fechamentoMesMB;

	private NfseConfiguracao configuracao;
	private NotaFiscalServico nota;
	private NotaFiscalServico notaSelecionada;
	/** Nota recém-autorizada cujo PDF é baixado automaticamente logo após a emissão. */
	private NotaFiscalServico notaParaPdf;
	private List<NotaFiscalServico> listaNotas = new ArrayList<>();
	private Integer mesFiltro;
	private Integer anoFiltro;
	/** Id do fechamento vindo da tela de Fechamento do Mês (?fechamento=ID). */
	private Long fechamentoId;
	private boolean abrirDialogAoCarregar;
	/** Faturamentos em aberto cobrados pela nota que está sendo emitida. */
	private List<FechamentoMes> itensFaturamento = new ArrayList<>();
	/** Faturamentos da nota recém-autorizada, para o usuário confirmar o faturamento. */
	private List<FechamentoMes> itensConfirmar = new ArrayList<>();
	private java.util.Map<Long, Boolean> marcarFaturado = new java.util.HashMap<>();
	private Date vencimentoFaturamento;
	private String nossoNumeroFaturamento;
	private String notaConfirmar;
	private List<SelectItem> locais = new ArrayList<>();
	private String avisoLocal;
	private List<NfseModeloDescricao> modelosDescricao = new ArrayList<>();
	/** Razão social oficial do CNPJ do cliente da nota (null se igual ou indisponível). */
	private String nomeReceita;
	/** Aviso quando a consulta do CNPJ não pôde ser feita. */
	private String avisoConsultaCnpj;
	/** CEP digitado na emissão (para corrigir o cadastro do cliente). */
	private String cepTomador;
	/** Motivo da rejeição da nota que está sendo reenviada. */
	private String motivoRejeicaoAnterior;
	private final java.util.Map<String, String> cacheNomeReceita = new java.util.HashMap<>();
	/** Clientes do combo de emissão (mesma lista/ordem da tela de contratos). */
	private List<Cliente> listaClientes;
	private NotaFiscalServico notaCancelar;
	private Integer motivoCancelamento = 1;
	private String justificativaCancelamento;

	@PostConstruct
	public void init() {
		configuracao = nfseService.carregarConfiguracao();
		modelosDescricao = nfseService.listarModelosDescricao();
		Calendar cal = Calendar.getInstance();
		mesFiltro = cal.get(Calendar.MONTH) + 1;
		anoFiltro = cal.get(Calendar.YEAR);
		buscar();
		novaNota();
		carregarFechamento();
	}

	/** Tela aberta a partir do Fechamento do Mês (nfse.jsf?fechamento=ID). */
	private void carregarFechamento() {
		try {
			String param = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap()
					.get("fechamento");
			if (param == null || !param.matches("\\d+")) {
				return;
			}
			fechamentoId = Long.valueOf(param);
			FechamentoMes f = daoFechamento.buscarPorId(FechamentoMes.class, fechamentoId);
			if (f == null || f.getInformacaoFinanceira() == null || f.getMes() == null || f.getAno() == null) {
				return;
			}
			nota = nfseEmissaoService.novaNota(f.getInformacaoFinanceira().getCliente(), f.getValorFinal(), f.getMes(),
					f.getAno(), nfseService.buscarVencimento(f.getId()));
			nota.setFechamentoMes(f);
			carregarItensFaturamento(f);
			nfseEmissaoService.definirLocalPrestacao(nota);
			carregarLocais();
			consultarNomeReceita();
			cepTomador = nota.getCliente() == null ? null : nota.getCliente().getCep();
			abrirDialogAoCarregar = true;
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	/**
	 * Faturamentos marcados no diálogo de faturamento (?itens=1,2,3): o valor da
	 * nota passa a ser a soma deles e o mês de referência o mais recente.
	 */
	private void carregarItensFaturamento(FechamentoMes origem) {
		itensFaturamento = new ArrayList<>();
		String param = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("itens");
		if (param == null || !param.matches("\\d+(,\\d+)*")) {
			return;
		}
		aplicarItensNaNota(buscarFechamentos(param, origem));
	}

	/** Valor = soma dos faturamentos; mês de referência = o mais recente; descrição regerada. */
	private void aplicarItensNaNota(List<FechamentoMes> itens) {
		itensFaturamento = itens;
		if (itensFaturamento.isEmpty()) {
			nota.setIdsFechamentos(null);
			return;
		}
		double total = 0;
		FechamentoMes ultimo = null;
		for (FechamentoMes f : itensFaturamento) {
			total += FechamentoMesMB.valorParaNota(f);
			if (ultimo == null || f.getAno() * 12 + f.getMes() > ultimo.getAno() * 12 + ultimo.getMes()) {
				ultimo = f;
			}
		}
		nota.setValor(Math.round(total * 100) / 100.0);
		nota.setMesReferencia(ultimo.getMes());
		nota.setAnoReferencia(ultimo.getAno());
		nota.setIdsFechamentos(idsDe(itensFaturamento));
		nfseEmissaoService.atualizarDescricao(nota);
	}

	/**
	 * Carrega os fechamentos pelos ids, só os do mesmo contrato da origem e ainda
	 * não faturados. Usa os objetos do diálogo de faturamento (com desconto e
	 * observação digitados) quando ainda estão na sessão.
	 */
	private List<FechamentoMes> buscarFechamentos(String ids, FechamentoMes origem) {
		List<FechamentoMes> lista = new ArrayList<>();
		List<FechamentoMes> daSessao = null;
		try {
			daSessao = fechamentoMesMB.getListaFechamentoMesExcedente();
		} catch (Exception e) {
			daSessao = null;
		}
		for (String s : ids.split(",")) {
			if (s.trim().isEmpty()) {
				continue;
			}
			Long id = Long.valueOf(s.trim());
			FechamentoMes f = null;
			if (daSessao != null) {
				for (FechamentoMes x : daSessao) {
					if (id.equals(x.getId())) {
						f = x;
					}
				}
			}
			if (f == null) {
				f = daoFechamento.buscarPorId(FechamentoMes.class, id);
			}
			if (f == null || Boolean.TRUE.equals(f.getFaturado()) || f.getMes() == null || f.getAno() == null) {
				continue;
			}
			if (origem != null && origem.getInformacaoFinanceira() != null && f.getInformacaoFinanceira() != null
					&& !java.util.Objects.equals(origem.getInformacaoFinanceira().getIdInformacaoFinanceiraUnico(),
							f.getInformacaoFinanceira().getIdInformacaoFinanceiraUnico())) {
				continue;
			}
			lista.add(f);
		}
		lista.sort((a, b) -> Integer.compare(a.getAno() * 12 + a.getMes(), b.getAno() * 12 + b.getMes()));
		return lista;
	}

	// ---------------------------------------------------- faturamentos em aberto do cliente

	/** Faturamentos em aberto do cliente da nota (diálogo aberto ao lado do combo de cliente). */
	private List<FechamentoMes> faturamentosAbertos = new ArrayList<>();
	private java.util.Map<Long, Boolean> selecaoAbertos = new java.util.HashMap<>();

	public void abrirFaturamentosAbertos() {
		faturamentosAbertos = new ArrayList<>();
		selecaoAbertos = new java.util.HashMap<>();
		if (nota == null || nota.getCliente() == null || nota.getCliente().getId() == null) {
			ExibirMensagem.exibirMensagemErro("Selecione o cliente primeiro.");
			return;
		}
		faturamentosAbertos = daoFechamento.listar(FechamentoMes.class,
				"informacaoFinanceira.cliente.id = " + nota.getCliente().getId()
						+ " and (faturado is false or faturado is null) and valorFaturar > 0 order by ano, mes");
		for (FechamentoMes f : itensFaturamento) {
			selecaoAbertos.put(f.getId(), true);
		}
		PrimeFaces.current().executeScript("PF('dlgFaturamentosAbertos').show();");
	}

	public List<FechamentoMes> getFaturamentosAbertos() {
		return faturamentosAbertos;
	}

	public java.util.Map<Long, Boolean> getSelecaoAbertos() {
		return selecaoAbertos;
	}

	public double getTotalSelecaoAbertos() {
		double total = 0;
		for (FechamentoMes f : faturamentosAbertos) {
			if (Boolean.TRUE.equals(selecaoAbertos.get(f.getId()))) {
				total += FechamentoMesMB.valorParaNota(f);
			}
		}
		return total;
	}

	/** Usa os faturamentos marcados na nota (valor, mês de referência e descrição). */
	public void usarFaturamentosSelecionados() {
		List<FechamentoMes> marcados = new ArrayList<>();
		for (FechamentoMes f : faturamentosAbertos) {
			if (Boolean.TRUE.equals(selecaoAbertos.get(f.getId()))) {
				marcados.add(f);
			}
		}
		if (marcados.isEmpty()) {
			ExibirMensagem.exibirMensagemErro("Marque pelo menos um faturamento.");
			return;
		}
		aplicarItensNaNota(marcados);
		// liga a nota ao fechamento mais recente (etiqueta de NFS-e no Fechamento do Mês)
		nota.setFechamentoMes(marcados.get(marcados.size() - 1));
		PrimeFaces.current().executeScript("PF('dlgFaturamentosAbertos').hide();");
	}

	/** Desfaz a ligação da nota com os faturamentos (o valor digitado fica como está). */
	public void desvincularFaturamentos() {
		itensFaturamento = new ArrayList<>();
		nota.setIdsFechamentos(null);
		PrimeFaces.current().executeScript("PF('dlgFaturamentosAbertos').hide();");
	}

	private static String idsDe(List<FechamentoMes> lista) {
		StringBuilder sb = new StringBuilder();
		for (FechamentoMes f : lista) {
			sb.append(sb.length() == 0 ? "" : ",").append(f.getId());
		}
		return sb.toString();
	}

	public List<FechamentoMes> getItensFaturamento() {
		return itensFaturamento;
	}

	/** Resumo dos faturamentos cobrados pela nota (mostrado no formulário de emissão). */
	public String getResumoFaturamentos() {
		if (itensFaturamento == null || itensFaturamento.isEmpty()) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		for (FechamentoMes f : itensFaturamento) {
			sb.append(sb.length() == 0 ? "" : ", ").append(String.format("%02d/%d", f.getMes(), f.getAno()))
					.append(" (R$ ").append(new java.text.DecimalFormat("#,##0.00",
							new java.text.DecimalFormatSymbols(new java.util.Locale("pt", "BR")))
							.format(FechamentoMesMB.valorParaNota(f))).append(")");
		}
		return (itensFaturamento.size() == 1 ? "Faturamento cobrado nesta nota: " : itensFaturamento.size()
				+ " faturamentos cobrados nesta nota: ") + sb
				+ (itensFaturamento.size() > 1 ? ". Confira se a descrição cita todos os meses." : ".");
	}

	public List<FechamentoMes> getItensConfirmar() {
		return itensConfirmar;
	}

	public java.util.Map<Long, Boolean> getMarcarFaturado() {
		return marcarFaturado;
	}

	public Date getVencimentoFaturamento() {
		return vencimentoFaturamento;
	}

	public void setVencimentoFaturamento(Date vencimentoFaturamento) {
		this.vencimentoFaturamento = vencimentoFaturamento;
	}

	public String getNossoNumeroFaturamento() {
		return nossoNumeroFaturamento;
	}

	public void setNossoNumeroFaturamento(String nossoNumeroFaturamento) {
		this.nossoNumeroFaturamento = nossoNumeroFaturamento;
	}

	public String getNotaConfirmar() {
		return notaConfirmar;
	}

	public double valorParaNota(FechamentoMes f) {
		return FechamentoMesMB.valorParaNota(f);
	}

	/** Prepara o diálogo "Confirmar faturamento" para a nota recém-autorizada. */
	private void prepararConfirmacaoFaturamento(NotaFiscalServico emitida) {
		itensConfirmar = new ArrayList<>(itensFaturamento);
		marcarFaturado = new java.util.HashMap<>();
		for (FechamentoMes f : itensConfirmar) {
			marcarFaturado.put(f.getId(), true);
		}
		vencimentoFaturamento = emitida.getDataBoleto();
		nossoNumeroFaturamento = null;
		notaConfirmar = emitida.getNumeroNfse();
	}

	/**
	 * Marca como faturados os faturamentos confirmados, igual ao botão
	 * "Confirmar Faturamento" do Fechamento do Mês: grava vencimento, nosso
	 * número e observação na parcela e tira o fechamento da lista em aberto.
	 */
	public void confirmarFaturamentos() {
		if (vencimentoFaturamento == null) {
			ExibirMensagem.exibirMensagemErro("Informe a data do vencimento.");
			return;
		}
		int feitos = 0, semParcela = 0;
		boolean origemFaturada = false;
		for (FechamentoMes f : itensConfirmar) {
			if (!Boolean.TRUE.equals(marcarFaturado.get(f.getId()))) {
				continue;
			}
			ContasReceberParcelas parcela = contasReceberParcelasService.buscarParcelaFechamentoMes(f.getId());
			if (parcela == null) {
				semParcela++;
				continue;
			}
			parcela.setBoletoEmitido(true);
			parcela.setNossoNumero(nossoNumeroFaturamento);
			parcela.setDataVencimento(vencimentoFaturamento);
			parcela.setObservacao(f.getObservacao());
			contasReceberParcelasService.inserirAlterar(parcela);
			f.setFechamentoAnteriorAberto(false);
			f.setFaturado(true);
			fechamentoMesService.inserirAlterar(f);
			feitos++;
			if (f.getId().equals(fechamentoId)) {
				origemFaturada = true;
			}
		}
		// mesma regra do Fechamento do Mês: o fechamento de onde partiu deixa de aparecer "em aberto"
		if (feitos > 0 && !origemFaturada && fechamentoId != null) {
			FechamentoMes origem = daoFechamento.buscarPorId(FechamentoMes.class, fechamentoId);
			if (origem != null) {
				origem.setFechamentoAnteriorAberto(false);
				fechamentoMesService.inserirAlterar(origem);
			}
		}
		itensConfirmar = new ArrayList<>();
		PrimeFaces.current().executeScript("PF('dlgConfirmarFaturamento').hide();");
		if (feitos == 0 && semParcela == 0) {
			ExibirMensagem.exibirMensagem("Nenhum faturamento marcado: nada foi alterado.");
		} else if (semParcela > 0) {
			ExibirMensagem.exibirMensagemErro(feitos + " faturamento(s) confirmado(s). " + semParcela
					+ " sem parcela no contas a receber (contrato anual/boleto): confirme pelo Fechamento do Mês.");
		} else {
			ExibirMensagem.exibirMensagem(feitos + " faturamento(s) confirmado(s) com sucesso!");
		}
	}

	public boolean isAbrirDialogAoCarregar() {
		return abrirDialogAoCarregar;
	}

	public void buscar() {
		StringBuilder cond = new StringBuilder("1=1");
		if (mesFiltro != null && mesFiltro > 0) {
			cond.append(" and month(dataEmissao) = ").append(mesFiltro);
		}
		if (anoFiltro != null && anoFiltro > 0) {
			cond.append(" and year(dataEmissao) = ").append(anoFiltro);
		}
		listaNotas = nfseService.listarNotas(cond.toString());
	}

	public void novaNota() {
		nota = nfseEmissaoService.novaNota(null, null);
		itensFaturamento = new ArrayList<>();
		carregarLocais();
		cepTomador = null;
		motivoRejeicaoAnterior = null;
		nomeReceita = null;
		avisoConsultaCnpj = null;
	}

	public void aplicarModeloDescricao(NfseModeloDescricao m) {
		nfseEmissaoService.aplicarModeloDescricao(nota, m.getTexto());
	}

	public List<NfseModeloDescricao> getModelosDescricao() {
		return modelosDescricao;
	}

	public void aoMudarReferencia() {
		nfseEmissaoService.atualizarDescricao(nota);
	}

	/** A competência (data da nota) define as alíquotas do mês. */
	public void aoMudarCompetencia() {
		nfseEmissaoService.aplicarAliquotasDoMes(nota);
	}

	/**
	 * Busca a razão social oficial do CNPJ (BrasilAPI). Se for diferente da do
	 * cadastro, a tela oferece usar a oficial. Falha na consulta = nada muda.
	 */
	private void consultarNomeReceita() {
		nomeReceita = null;
		avisoConsultaCnpj = null;
		if (nota == null || nota.getCliente() == null) {
			return;
		}
		String cnpj = nota.getCliente().getCpfCnpj() == null ? "" : nota.getCliente().getCpfCnpj().replaceAll("\\D", "");
		if (cnpj.length() != 14) {
			return; // CPF: não há consulta pública; vale o cadastro
		}
		String oficial = cacheNomeReceita.get(cnpj);
		if (oficial == null) {
			util.nfse.ConsultaCnpj.Resultado r = util.nfse.ConsultaCnpj.consultar(cnpj);
			oficial = r.razaoSocial;
			if (oficial != null) {
				cacheNomeReceita.put(cnpj, oficial); // falhas não ficam guardadas: tenta de novo
			} else if (r.naoEncontrado) {
				avisoConsultaCnpj = "CNPJ " + nota.getCliente().getCpfCnpj() + " não encontrado na base da Receita."
						+ " Confira o CNPJ no cadastro do cliente; a nota pode ser rejeitada.";
			} else {
				avisoConsultaCnpj = "Não foi possível conferir a razão social na Receita agora (consulta de CNPJ"
						+ " indisponível). A nota vai com o nome do cadastro: " + nota.getCliente().getNomeRazaoSocial()
						+ ". Se quiser, escolha o cliente de novo para tentar outra vez.";
			}
		}
		if (oficial != null && !util.nfse.ConsultaCnpj.mesmoNome(oficial, nota.getCliente().getNomeRazaoSocial())) {
			nomeReceita = oficial;
		}
	}

	public String getAvisoConsultaCnpj() {
		return avisoConsultaCnpj;
	}

	public String getNomeReceita() {
		return nomeReceita;
	}

	/** Usa a razão social oficial só nesta nota. */
	public void usarNomeReceita() {
		if (nomeReceita != null) {
			nota.setNomeTomador(nomeReceita);
		}
	}

	/** Usa a razão social oficial nesta nota e atualiza o cadastro do cliente. */
	public void usarNomeReceitaEAtualizarCadastro() {
		if (nomeReceita == null || nota.getCliente() == null) {
			return;
		}
		nfseService.atualizarNomeCliente(nota.getCliente().getId(), nomeReceita);
		nota.getCliente().setNomeRazaoSocial(nomeReceita);
		nota.setNomeTomador(null);
		nomeReceita = null;
		ExibirMensagem.exibirMensagem("Razão social do cliente atualizada no cadastro.");
	}

	/** Usa o nome do cadastro (desfaz a escolha do nome da Receita). */
	/** Grava o CEP digitado no cadastro do cliente; a nota passa a usar o novo CEP. */
	public void salvarCepCliente() {
		if (nota == null || nota.getCliente() == null) {
			return;
		}
		String cep = cepTomador == null ? "" : cepTomador.replaceAll("\\D", "");
		if (cep.length() != 8) {
			ExibirMensagem.exibirMensagemErro("O CEP deve ter 8 dígitos.");
			return;
		}
		nfseService.atualizarCepClienteTransacao(nota.getCliente().getId(), cep);
		nota.getCliente().setCep(cep);
		cepTomador = cep;
		ExibirMensagem.exibirMensagem("CEP do cliente atualizado no cadastro. Pode emitir.");
	}

	public String getCepTomador() {
		return cepTomador;
	}

	public void setCepTomador(String cepTomador) {
		this.cepTomador = cepTomador;
	}

	public String getMotivoRejeicaoAnterior() {
		return motivoRejeicaoAnterior;
	}

	/** Endereço do cliente que vai na nota, em uma linha. */
	public String getEnderecoTomador() {
		if (nota == null || nota.getCliente() == null) {
			return null;
		}
		Cliente c = nota.getCliente();
		StringBuilder sb = new StringBuilder();
		sb.append(c.getEndereco() == null ? "(sem logradouro)" : c.getEndereco());
		sb.append(", ").append(c.getNumero() == null || c.getNumero().isEmpty() ? "S/N" : c.getNumero());
		if (c.getBairro() != null && !c.getBairro().isEmpty()) {
			sb.append(" - ").append(c.getBairro());
		}
		if (c.getCidade() != null) {
			sb.append(" - ").append(c.getCidade().getNome());
			if (c.getCidade().getEstado() != null) {
				sb.append("/").append(c.getCidade().getEstado().getSigla());
			}
		}
		return sb.toString();
	}

	public void usarNomeCadastro() {
		nota.setNomeTomador(null);
	}

	/** Opções de município da prestação: cidades dos pontos de coleta. */
	private void carregarLocais() {
		locais = new ArrayList<>();
		avisoLocal = null;
		if (nota == null || nota.getCliente() == null) {
			return;
		}
		List<String> nomes = new ArrayList<>();
		List<String> semIbge = new ArrayList<>();
		java.util.Map<String, String> opcoes = new java.util.LinkedHashMap<>();
		for (Cidade c : nfseEmissaoService.cidadesPrestacao(nota)) {
			String nome = c.getNome() + (c.getEstado() == null ? "" : "-" + c.getEstado().getSigla());
			if (c.getCodigoIbge() == null || c.getCodigoIbge().trim().isEmpty()) {
				semIbge.add(nome);
				nomes.add(nome);
			} else if (opcoes.put(c.getCodigoIbge().trim(), nome) == null) {
				nomes.add(nome);
			}
		}
		Cidade doCliente = nota.getCliente().getCidade();
		if (doCliente != null && doCliente.getCodigoIbge() != null && !doCliente.getCodigoIbge().trim().isEmpty()
				&& !opcoes.containsKey(doCliente.getCodigoIbge().trim())) {
			opcoes.put(doCliente.getCodigoIbge().trim(), doCliente.getNome() + " (cidade do cliente, sem ponto de coleta)");
		}
		String atual = nota.getCodigoMunicipioPrestacao();
		if (atual != null && !atual.isEmpty() && !opcoes.containsKey(atual)) {
			opcoes.put(atual, "IBGE " + atual);
		}
		for (java.util.Map.Entry<String, String> e : opcoes.entrySet()) {
			locais.add(new SelectItem(e.getKey(), e.getValue()));
		}
		if (!semIbge.isEmpty()) {
			avisoLocal = "Cidade de ponto de coleta sem código IBGE: " + String.join(", ", semIbge)
					+ ". Preencha em Cadastros > Cidades.";
		} else if (nomes.isEmpty()) {
			avisoLocal = "Cliente sem ponto de coleta com cidade. Escolha o município da prestação.";
		} else if (nomes.size() > 1) {
			avisoLocal = "Coletas em mais de uma cidade (" + String.join(", ", nomes) + "). Escolha o município da prestação"
					+ " desta nota.";
		}
	}

	public List<SelectItem> getLocais() {
		return locais;
	}

	public String getAvisoLocal() {
		return avisoLocal;
	}

	public String getAvisoAliquota() {
		if (nota == null || nota.getCompetencia() == null || nota.getPercentualTributosSimples() != null
				|| configuracao.getOpcaoSimplesNacional() == null || configuracao.getOpcaoSimplesNacional() != 3) {
			return null;
		}
		return "Não há % do Simples cadastrado para " + new java.text.SimpleDateFormat("MM/yyyy").format(nota.getCompetencia())
				+ ". Cadastre em Configuração NFS-e > % do Simples por mês, ou digite o valor abaixo.";
	}

	public void aoMudarClienteOuCompetencia() {
		// trocou o cliente: o fechamento de origem não vale mais
		if (nota.getFechamentoMes() != null && nota.getFechamentoMes().getInformacaoFinanceira() != null
				&& nota.getCliente() != null && !nota.getCliente().getId()
						.equals(nota.getFechamentoMes().getInformacaoFinanceira().getCliente().getId())) {
			nota.setFechamentoMes(null);
			itensFaturamento = new ArrayList<>();
			nota.setIdsFechamentos(null);
		}
		if (!itensFaturamento.isEmpty() && (nota.getCliente() == null || itensFaturamento.get(0)
				.getInformacaoFinanceira() == null || !nota.getCliente().getId()
						.equals(itensFaturamento.get(0).getInformacaoFinanceira().getCliente().getId()))) {
			itensFaturamento = new ArrayList<>();
			nota.setIdsFechamentos(null);
			nota.setFechamentoMes(null);
		}
		nota.setNomeTomador(null);
		consultarNomeReceita();
		cepTomador = nota.getCliente() == null ? null : nota.getCliente().getCep();
		motivoRejeicaoAnterior = null;
		nfseEmissaoService.atualizarPadroesCliente(nota);
		carregarLocais();
	}

	/**
	 * Texto do cliente no combo: o mesmo da tela de contratos, com o CPF/CNPJ
	 * formatado logo depois da razão social.
	 */
	public String rotuloCliente(Cliente c) {
		if (c == null) {
			return "";
		}
		String completo = c.getNomeRazaoSocialNomeFantasiaEndereco();
		String razao = c.getNomeRazaoSocial() == null ? "" : c.getNomeRazaoSocial();
		String doc = formatarDocumento(c.getCpfCnpj());
		if (doc.isEmpty()) {
			return completo;
		}
		if (!razao.isEmpty() && completo.startsWith(razao)) {
			return razao + " - " + doc + completo.substring(razao.length());
		}
		return doc + " - " + completo;
	}

	/** 00.000.000/0000-00 para CNPJ, 000.000.000-00 para CPF; outro formato fica como está. */
	public static String formatarDocumento(String documento) {
		String d = documento == null ? "" : documento.replaceAll("\\D", "");
		if (d.length() == 14) {
			return "CNPJ " + d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/"
					+ d.substring(8, 12) + "-" + d.substring(12);
		}
		if (d.length() == 11) {
			return "CPF " + d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
		}
		return documento == null ? "" : documento.trim();
	}

	public List<Cliente> getListaClientes() {
		if (listaClientes == null) {
			listaClientes = daoCliente.listaComStatus(Cliente.class, "cidade.nome, nomeRazaoSocial");
		}
		return listaClientes;
	}

	public List<Cliente> completarCliente(String str) {
		List<Cliente> selecionados = new ArrayList<>();
		String q = str == null ? "" : str.toLowerCase();
		for (Cliente c : daoCliente.listaComStatus(Cliente.class, "nomeRazaoSocial")) {
			String nome = c.getNomeRazaoSocial() == null ? "" : c.getNomeRazaoSocial().toLowerCase();
			String fantasia = c.getNomeFantasia() == null ? "" : c.getNomeFantasia().toLowerCase();
			String doc = c.getCpfCnpj() == null ? "" : c.getCpfCnpj();
			if (nome.contains(q) || fantasia.contains(q) || doc.contains(q)) {
				selecionados.add(c);
			}
		}
		return selecionados;
	}

	/** Pendências de cadastro do cliente que impedem ou empobrecem a nota. */
	public String getAvisoCliente() {
		if (nota == null || nota.getCliente() == null) {
			return null;
		}
		Cliente c = nota.getCliente();
		List<String> faltando = new ArrayList<>();
		String doc = c.getCpfCnpj() == null ? "" : c.getCpfCnpj().replaceAll("\\D", "");
		if (doc.length() != 11 && doc.length() != 14) {
			faltando.add("CPF/CNPJ");
		}
		if (c.getCidade() == null || c.getCidade().getCodigoIbge() == null
				|| c.getCidade().getCodigoIbge().isEmpty()) {
			faltando.add("código IBGE da cidade (Cadastros > Cidades)");
		}
		if (c.getCep() == null || c.getCep().replaceAll("\\D", "").length() != 8) {
			faltando.add("CEP");
		}
		if (faltando.isEmpty()) {
			return null;
		}
		return "Cadastro do cliente incompleto: " + String.join(", ", faltando)
				+ (doc.length() == 11 || doc.length() == 14 ? ". A nota sai sem o endereço do tomador." : ".");
	}

	/** Avisa se já existe nota emitida/pendente para o mesmo cliente e competência. */
	public String getAvisoDuplicidade() {
		if (nota == null || nota.getCliente() == null || nota.getCliente().getId() == null
				|| nota.getMesReferencia() == null || nota.getAnoReferencia() == null) {
			return null;
		}
		List<NotaFiscalServico> existentes = nfseService.listarNotas("cliente.id = " + nota.getCliente().getId()
				+ " and situacao in ('" + NotaFiscalServico.SITUACAO_EMITIDA + "','"
				+ NotaFiscalServico.SITUACAO_PENDENTE + "') and mesReferencia = " + nota.getMesReferencia() + " and anoReferencia = "
				+ nota.getAnoReferencia());
		if (existentes.isEmpty()) {
			return null;
		}
		NotaFiscalServico n = existentes.get(0);
		return "Atenção: já existe NFS-e " + n.getSituacao().toLowerCase()
				+ (n.getNumeroNfse() != null ? " nº " + n.getNumeroNfse() : "") + " para este cliente neste mês de referência"
				+ " (R$ " + String.format("%.2f", n.getValor()) + ").";
	}

	public void emitir() {
		if (nota.getCliente() == null) {
			ExibirMensagem.exibirMensagemErro("Selecione o cliente.");
			return;
		}
		try {
			nota.setUsuarioEmissao(usuarioLogado());
			nota = nfseEmissaoService.emitir(nota);
			if (nota.isEmitida()) {
				ExibirMensagem.exibirMensagem("NFS-e " + (nota.getNumeroNfse() == null ? "" : "nº " + nota.getNumeroNfse() + " ")
						+ "emitida com sucesso!");
				PrimeFaces.current().executeScript("PF('dlgEmitirNfse').hide();");
				// faturamentos cobrados pela nota: pergunta se já pode marcá-los como faturados
				if (!itensFaturamento.isEmpty()) {
					prepararConfirmacaoFaturamento(nota);
					PrimeFaces.current().executeScript("PF('dlgConfirmarFaturamento').show();");
				}
				// baixa o PDF da nota autorizada (o download precisa de uma requisição não-ajax)
				notaParaPdf = nota;
				PrimeFaces.current().executeScript(
						"setTimeout(function(){ document.getElementById('frmPdfAuto:btnPdfAuto').click(); }, 400);");
				novaNota();
			} else {
				ExibirMensagem.exibirMensagemErro("Nota rejeitada pela Sefin Nacional: " + nota.getMensagemRetorno());
				// número da DPS já foi consumido: prepara nova tentativa com os mesmos dados
				nota = copiarParaNovaTentativa(nota);
				carregarLocais();
			}
		} catch (NfseFalhaComunicacaoException e) {
			ExibirMensagem.exibirMensagemErro(e.getMessage()
					+ " A nota ficou PENDENTE: use o botão Consultar na lista antes de emitir de novo.");
			PrimeFaces.current().executeScript("PF('dlgEmitirNfse').hide();");
			novaNota();
		} catch (NfseException e) {
			ExibirMensagem.exibirMensagemErro(e.getMessage());
		} catch (Exception e) {
			e.printStackTrace();
			ExibirMensagem.exibirMensagemErro("Erro inesperado ao emitir: " + e.getMessage());
		}
		buscar();
	}

	// ---------------- Cancelamento ----------------

	public void prepararCancelamento(NotaFiscalServico n) {
		notaCancelar = n;
		motivoCancelamento = 1;
		justificativaCancelamento = "";
	}

	public void cancelar() {
		if (notaCancelar == null) {
			return;
		}
		String just = justificativaCancelamento == null ? "" : justificativaCancelamento.trim();
		if (just.length() < 15) {
			ExibirMensagem.exibirMensagemErro("Escreva a justificativa com pelo menos 15 caracteres.");
			return;
		}
		try {
			NotaFiscalServico n = nfseEmissaoService.cancelar(notaCancelar, motivoCancelamento, just,
					usuarioLogado());
			ExibirMensagem.exibirMensagem("NFS-e " + (n.getNumeroNfse() == null ? "" : "nº " + n.getNumeroNfse() + " ")
					+ "cancelada com sucesso.");
			PrimeFaces.current().executeScript("PF('dlgCancelarNfse').hide();");
			notaCancelar = null;
		} catch (NfseException e) {
			ExibirMensagem.exibirMensagemErro(e.getMessage());
		} catch (Exception e) {
			e.printStackTrace();
			ExibirMensagem.exibirMensagemErro("Erro inesperado ao cancelar: " + e.getMessage());
		}
		buscar();
	}

	public StreamedContent baixarXmlCancelamento(NotaFiscalServico n) {
		if (n.getXmlEventoCancelamento() == null) {
			ExibirMensagem.exibirMensagemErro("Nota sem XML de cancelamento.");
			return null;
		}
		return new DefaultStreamedContent(
				new ByteArrayInputStream(n.getXmlEventoCancelamento().getBytes(StandardCharsets.UTF_8)),
				"application/xml", "Cancelamento-NFSe-" + n.getChaveAcesso() + ".xml");
	}

	public NotaFiscalServico getNotaCancelar() {
		return notaCancelar;
	}

	public Integer getMotivoCancelamento() {
		return motivoCancelamento;
	}

	public void setMotivoCancelamento(Integer motivoCancelamento) {
		this.motivoCancelamento = motivoCancelamento;
	}

	public String getJustificativaCancelamento() {
		return justificativaCancelamento;
	}

	public void setJustificativaCancelamento(String justificativaCancelamento) {
		this.justificativaCancelamento = justificativaCancelamento;
	}

	public void consultar(NotaFiscalServico n) {
		try {
			NotaFiscalServico atualizada = nfseEmissaoService.consultarSituacao(n);
			ExibirMensagem.exibirMensagem("Situação: " + atualizada.getSituacao());
		} catch (NfseException e) {
			ExibirMensagem.exibirMensagemErro(e.getMessage());
		} catch (Exception e) {
			e.printStackTrace();
			ExibirMensagem.exibirMensagemErro("Erro ao consultar: " + e.getMessage());
		}
		buscar();
	}

	/** Reaproveita os dados de uma nota rejeitada para corrigir e reenviar. */
	public void reemitir(NotaFiscalServico n) {
		motivoRejeicaoAnterior = n.getMensagemRetorno();
		cepTomador = n.getCliente() == null ? null : n.getCliente().getCep();
		nota = copiarParaNovaTentativa(n);
		// recupera os faturamentos que a nota rejeitada cobrava
		itensFaturamento = n.getIdsFechamentos() == null ? new ArrayList<>()
				: buscarFechamentos(n.getIdsFechamentos(), n.getFechamentoMes());
		carregarLocais();
	}

	public StreamedContent baixarXml(NotaFiscalServico n) {
		String xml = n.getXmlNfse() != null ? n.getXmlNfse() : n.getXmlDps();
		if (xml == null) {
			ExibirMensagem.exibirMensagemErro("Nota sem XML.");
			return null;
		}
		String nome = n.getXmlNfse() != null ? "NFSe-" + n.getChaveAcesso() + ".xml" : n.getIdDps() + ".xml";
		return new DefaultStreamedContent(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
				"application/xml", nome);
	}

	/** Link da consulta pública da nota no portal nacional (o mesmo do QR Code do PDF). */
	public String urlConsulta(String chave) {
		return util.nfse.DanfseLocal.urlConsulta(chave);
	}

	/** PDF da nota que acabou de ser autorizada (chamado pelo botão oculto frmPdfAuto). */
	public StreamedContent baixarPdfEmitida() {
		NotaFiscalServico n = notaParaPdf;
		notaParaPdf = null;
		return n == null ? null : baixarPdf(n);
	}

	public StreamedContent baixarPdf(NotaFiscalServico n) {
		try {
			NfseEmissaoService.PdfNota pdf = nfseEmissaoService.obterPdf(n);
			return new DefaultStreamedContent(new ByteArrayInputStream(pdf.conteudo), "application/pdf",
					"NFSe-" + (n.getNumeroNfse() != null ? n.getNumeroNfse() : n.getChaveAcesso())
							+ (n.isCancelada() ? "-CANCELADA" : "") + ".pdf");
		} catch (NfseException e) {
			ExibirMensagem.exibirMensagemErro(e.getMessage());
			return null;
		}
	}

	public double getTotalEmitido() {
		double total = 0;
		for (NotaFiscalServico n : listaNotas) {
			if (n.isEmitida() && n.getValor() != null) {
				total += n.getValor();
			}
		}
		return total;
	}

	public int getQuantidadeEmitidas() {
		int q = 0;
		for (NotaFiscalServico n : listaNotas) {
			if (n.isEmitida()) {
				q++;
			}
		}
		return q;
	}

	public boolean isConfiguracaoIncompleta() {
		return configuracao == null || !configuracao.isCertificadoCarregado()
				|| configuracao.getCnpjPrestador() == null || configuracao.getCnpjPrestador().isEmpty()
				|| configuracao.getCodigoMunicipioEmissor() == null
				|| configuracao.getCodigoMunicipioEmissor().isEmpty();
	}

	private NotaFiscalServico copiarParaNovaTentativa(NotaFiscalServico origem) {
		NotaFiscalServico n = new NotaFiscalServico();
		n.setCliente(origem.getCliente());
		n.setFechamentoMes(origem.getFechamentoMes());
		n.setCompetencia(origem.getCompetencia());
		n.setMesReferencia(origem.getMesReferencia());
		n.setAnoReferencia(origem.getAnoReferencia());
		n.setDataBoleto(origem.getDataBoleto());
		n.setIdsFechamentos(origem.getIdsFechamentos());
		n.setNomeTomador(origem.getNomeTomador());
		n.setValor(origem.getValor());
		n.setDescricaoServico(origem.getDescricaoServico());
		n.setCodigoTributacaoNacional(origem.getCodigoTributacaoNacional());
		n.setCodigoTributacaoMunicipal(origem.getCodigoTributacaoMunicipal());
		n.setCodigoMunicipioPrestacao(origem.getCodigoMunicipioPrestacao());
		n.setRetencaoIssqn(origem.getRetencaoIssqn());
		n.setAliquotaIss(origem.getAliquotaIss());
		n.setPercentualTributosSimples(origem.getPercentualTributosSimples());
		return n;
	}

	private static String usuarioLogado() {
		try {
			Authentication a = SecurityContextHolder.getContext().getAuthentication();
			return a == null ? null : a.getName();
		} catch (Exception e) {
			return null;
		}
	}

	public Date getHoje() {
		return new Date();
	}

	public NfseConfiguracao getConfiguracao() {
		return configuracao;
	}

	public NotaFiscalServico getNota() {
		return nota;
	}

	public void setNota(NotaFiscalServico nota) {
		this.nota = nota;
	}

	public NotaFiscalServico getNotaSelecionada() {
		return notaSelecionada;
	}

	public void setNotaSelecionada(NotaFiscalServico notaSelecionada) {
		this.notaSelecionada = notaSelecionada;
	}

	public List<NotaFiscalServico> getListaNotas() {
		return listaNotas;
	}

	public Integer getMesFiltro() {
		return mesFiltro;
	}

	public void setMesFiltro(Integer mesFiltro) {
		this.mesFiltro = mesFiltro;
	}

	public Integer getAnoFiltro() {
		return anoFiltro;
	}

	public void setAnoFiltro(Integer anoFiltro) {
		this.anoFiltro = anoFiltro;
	}

	public Long getFechamentoId() {
		return fechamentoId;
	}

	public void setFechamentoId(Long fechamentoId) {
		this.fechamentoId = fechamentoId;
	}
}
