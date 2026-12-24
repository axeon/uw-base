package uw.common.app.conf;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import uw.common.annotation.MaskData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Spring 容器的 JsonMapper 经 commonAppJsonMapperCustomizer 挂上了口令掩码模块：出口掩码、进口令判定，与 JsonUtils 一致。
 */
class MaskCustomizerTest {

    static class Host {

        @MaskData
        private String agentSecret;

        public String getAgentSecret() {
            return agentSecret;
        }

        public void setAgentSecret(String agentSecret) {
            this.agentSecret = agentSecret;
        }

    }

    /**
     * 定制后的 mapper：口令序列化为固定掩码；反序列化原样接收，与 JsonUtils 一致。
     */
    @Test
    void springMapperMasksSecretsOnOutputAndTakesInputAsIs() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new UwCommonAppAutoConfiguration(new UwCommonAppProperties()).commonAppJsonMapperCustomizer().customize(builder);
        JsonMapper mapper = builder.build();

        Host host = new Host();
        host.setAgentSecret("real");
        assertEquals("{\"agentSecret\":\"**********\"}", mapper.writeValueAsString(host));

        assertEquals("****", mapper.readValue("{\"agentSecret\":\"****\"}", Host.class).getAgentSecret());
        assertEquals("new", mapper.readValue("{\"agentSecret\":\"new\"}", Host.class).getAgentSecret());
        assertNull(mapper.readValue("{}", Host.class).getAgentSecret());
    }

}
