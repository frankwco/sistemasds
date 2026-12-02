package util;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;

/**
 * Agendador das campanhas de e-mail promocional (tela base/emailPromocional).
 *
 * A cada poucos segundos chama /rest/emailPromocional/processar, que envia
 * no máximo UM e-mail, e só se o intervalo, a janela de horário e o limite
 * diário da campanha permitirem — o ritmo real de envio é controlado lá, pela
 * configuração de cada campanha, e não por este tique.
 *
 * Mesmo esquema do FirebaseSyncSchedulerListener: loopback HTTP para o
 * próprio REST, porque o EntityManager é @RequestScoped (só existe dentro de
 * uma requisição). Como a fila fica no banco, um restart/redeploy do servidor
 * não perde nada: o envio continua de onde parou.
 *
 * Propriedades de sistema (opcionais):
 *   emailPromocional.habilitado      (padrão "true")
 *   emailPromocional.porta           (padrão = firebaseSync.porta ou "8080")
 *   emailPromocional.tiqueSegundos   (padrão "10")
 */
public class CampanhaEmailSchedulerListener implements ServletContextListener {

	private static final int ATRASO_INICIAL_SEGUNDOS = 90;

	private ScheduledExecutorService executor;

	@Override
	public void contextInitialized(ServletContextEvent sce) {
		if (!Boolean.parseBoolean(System.getProperty("emailPromocional.habilitado", "true"))) {
			System.out.println("[EmailPromocional] Desabilitado via emailPromocional.habilitado=false");
			return;
		}
		String porta = System.getProperty("emailPromocional.porta", System.getProperty("firebaseSync.porta", "8080"));
		int tique = lerInteiro("emailPromocional.tiqueSegundos", 10);
		String url = "http://localhost:" + porta + sce.getServletContext().getContextPath()
				+ "/rest/emailPromocional/processar";

		ThreadFactory threadFactory = r -> {
			Thread t = new Thread(r, "email-promocional-scheduler");
			t.setDaemon(true);
			return t;
		};
		executor = Executors.newSingleThreadScheduledExecutor(threadFactory);
		executor.scheduleWithFixedDelay(() -> chamar(url), ATRASO_INICIAL_SEGUNDOS, tique, TimeUnit.SECONDS);
		System.out.println("[EmailPromocional] Agendado: " + url + " a cada " + tique + "s");
	}

	@Override
	public void contextDestroyed(ServletContextEvent sce) {
		if (executor != null) {
			executor.shutdownNow();
		}
	}

	private void chamar(String urlStr) {
		HttpURLConnection conn = null;
		try {
			conn = (HttpURLConnection) new URL(urlStr).openConnection();
			conn.setRequestMethod("GET");
			conn.setRequestProperty("X-App-Key",
					System.getProperty("appApiKey", "gf-app-7f3a9c2e-51b6-4d8a-9c0f-2e6a8b1d4f77"));
			conn.setConnectTimeout(10000);
			conn.setReadTimeout(120000);
			int status = conn.getResponseCode();
			if (status != 200) {
				System.err.println("[EmailPromocional] processar retornou status " + status);
			}
		} catch (Exception e) {
			// Falha pontual (servidor subindo etc.) não derruba o agendamento.
			System.err.println("[EmailPromocional] Falha ao chamar processar: " + e.getMessage());
		} finally {
			if (conn != null) {
				conn.disconnect();
			}
		}
	}

	private int lerInteiro(String chave, int padrao) {
		try {
			return Integer.parseInt(System.getProperty(chave, String.valueOf(padrao)));
		} catch (NumberFormatException e) {
			return padrao;
		}
	}
}
