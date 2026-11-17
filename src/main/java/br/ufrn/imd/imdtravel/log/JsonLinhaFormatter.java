package br.ufrn.imd.imdtravel.log;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.logging.structured.StructuredLogFormatter;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Formata cada evento de log como um objeto JSON numa única linha, com os campos
 * obrigatórios ts, svc, cid, event e ms, seguidos dos pares chave-valor do evento.
 *
 * Logs da própria aplicação usam a mensagem como nome do evento (ex.: "compra.concluida").
 * Logs do Spring/Tomcat viram event = "framework" com a mensagem em "msg", para que nada
 * saia como texto livre.
 */
public class JsonLinhaFormatter implements StructuredLogFormatter<ILoggingEvent> {

    private static final String PACOTE_APP = "br.ufrn.imd.imdtravel";
    private static final String SVC = "imdtravel";
    private final ObjectMapper json = new ObjectMapper();

    @Override
    public String format(ILoggingEvent e) {
        Map<String, Object> linha = new LinkedHashMap<>();
        linha.put("ts", Instant.ofEpochMilli(e.getTimeStamp()).toString());
        linha.put("svc", SVC);
        linha.put("cid", e.getMDCPropertyMap().get(Correlacao.MDC_CID));
        // A classe principal só emite as mensagens de boot do Spring: tratadas como "framework".
        boolean daApp = e.getLoggerName().startsWith(PACOTE_APP + ".")
                && !e.getLoggerName().equals(PACOTE_APP + ".ImdTravelApplication");
        linha.put("event", daApp ? e.getFormattedMessage() : "framework");
        linha.put("ms", null);
        linha.put("level", e.getLevel().toString());
        if (!daApp) {
            linha.put("logger", e.getLoggerName());
            linha.put("msg", e.getFormattedMessage());
        }
        if (e.getKeyValuePairs() != null) {
            for (KeyValuePair kv : e.getKeyValuePairs()) {
                linha.put(kv.key, kv.value);
            }
        }
        IThrowableProxy t = e.getThrowableProxy();
        if (t != null) {
            linha.put("exception", t.getClassName() + ": " + t.getMessage());
        }
        try {
            return json.writeValueAsString(linha) + "\n";
        } catch (JsonProcessingException ex) {
            return "{\"svc\":\"" + SVC + "\",\"event\":\"log.erro-de-formatacao\"}\n";
        }
    }
}
