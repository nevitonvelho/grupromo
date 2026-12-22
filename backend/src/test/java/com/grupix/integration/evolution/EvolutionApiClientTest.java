package com.grupix.integration.evolution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.grupix.integration.evolution.EvolutionModels.ConnectionState;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Contrato com a Evolution API v2.3 — respostas reais capturadas da versão 2.3.7. */
class EvolutionApiClientTest {

    private static final String BASE = "http://evolution:8080";
    private MockRestServiceServer server;
    private EvolutionApiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new EvolutionApiClient(
                new EvolutionProperties(BASE, "global-key", "http://backend:8080", Duration.ofSeconds(1), Duration.ofSeconds(1)),
                builder, true);
    }

    @Test
    void createInstanceSendsApiKeyAndBaileysIntegration() {
        server.expect(requestTo(BASE + "/instance/create"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("apikey", "global-key"))
            .andExpect(jsonPath("$.instanceName").value("gx-abc"))
            .andExpect(jsonPath("$.integration").value("WHATSAPP-BAILEYS"))
            .andExpect(jsonPath("$.qrcode").value(false))
            .andRespond(withSuccess("""
                {"instance":{"instanceName":"gx-abc","instanceId":"e466","integration":"WHATSAPP-BAILEYS","status":"close"},
                 "hash":"TOKEN","webhook":{},"settings":{}}""", MediaType.APPLICATION_JSON));
        client.createInstance("gx-abc");
        server.verify();
    }

    @Test
    void setWebhookSendsSecretHeaderAndEvents() {
        server.expect(requestTo(BASE + "/webhook/set/gx-abc"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.webhook.enabled").value(true))
            .andExpect(jsonPath("$.webhook.url").value("http://backend:8080/webhooks/evolution/1"))
            .andExpect(jsonPath("$.webhook.headers.X-Grupix-Webhook-Secret").value("s3cr3t"))
            .andExpect(jsonPath("$.webhook.events[0]").value("CONNECTION_UPDATE"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        client.setWebhook("gx-abc", client.webhookUrl("1"), Map.of("X-Grupix-Webhook-Secret", "s3cr3t"));
        server.verify();
    }

    @Test
    void membersInviteSendsBothPermissions() {
        server.expect(requestTo(BASE + "/baileys/sendNode/gx-abc"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.stanza.attrs.to").value("1@g.us"))
            .andExpect(jsonPath("$.stanza.attrs.xmlns").value("w:g2"))
            .andExpect(jsonPath("$.stanza.content[0].tag").value("member_add_mode"))
            .andExpect(jsonPath("$.stanza.content[0].content").value("all_member_add"))
            .andRespond(withSuccess());
        server.expect(requestTo(BASE + "/baileys/sendNode/gx-abc"))
            .andExpect(jsonPath("$.stanza.attrs.xmlns").value("w:mex"))
            // sem "@" no texto: o Baileys o codificaria como JID
            .andExpect(jsonPath("$.stanza.content[0].content").value(
                "{\"variables\":{\"group_id\":\"1\\u0040g.us\",\"update\":{\"member_link_mode\":\"ALL_MEMBER_LINK\"}}}"))
            .andRespond(withSuccess());
        client.setGroupMembersInvite("gx-abc", "1@g.us", true);
        server.verify();
    }

    @Test
    void promoteFailsWhenWhatsAppRefusesTheParticipant() {
        String url = BASE + "/group/updateParticipant/gx-abc?groupJid=1@g.us";
        server.expect(requestTo(url)).andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.action").value("promote"))
            .andExpect(jsonPath("$.participants[0]").value("5511922220000"))
            .andRespond(withSuccess("{\"updateParticipants\":[{\"status\":\"200\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(url))
            .andRespond(withSuccess("{\"updateParticipants\":[{\"status\":\"403\"}]}", MediaType.APPLICATION_JSON));
        client.promoteToAdmin("gx-abc", "1@g.us", "5511922220000");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.promoteToAdmin("gx-abc", "1@g.us", "5511922220000"))
            .isInstanceOf(EvolutionException.class);
        server.verify();
    }

    @Test
    void addsParticipantAcceptsInviteAndReadsMembers() {
        server.expect(requestTo(BASE + "/group/updateParticipant/gx-abc?groupJid=1@g.us"))
            .andExpect(jsonPath("$.action").value("add"))
            .andRespond(withSuccess("{\"updateParticipants\":[{\"status\":\"403\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/group/acceptInviteCode/gx-def?inviteCode=ABC")).andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("{\"accepted\":true}", MediaType.APPLICATION_JSON));
        String url = BASE + "/group/findGroupInfos/gx-abc?groupJid=1@g.us";
        server.expect(requestTo(url)).andRespond(withSuccess("""
            {"id":"1@g.us","participants":[{"id":"9@lid","phoneNumber":"5511911110000@s.whatsapp.net","admin":"superadmin"},
             {"id":"5511922220000@s.whatsapp.net","admin":null}]}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo(url)).andRespond(withSuccess(
            "{\"id\":\"1@g.us\",\"participants\":[{\"id\":\"9@lid\"}]}", MediaType.APPLICATION_JSON));

        assertThat(client.addParticipant("gx-abc", "1@g.us", "5511922220000")).isEqualTo(403);
        client.acceptInvite("gx-def", "ABC");
        var members = client.groupMembers("gx-abc", "1@g.us");
        assertThat(members.complete()).isTrue();
        assertThat(members.rolesByPhone()).containsEntry("5511911110000", EvolutionModels.GroupRole.SUPERADMIN)
            .containsEntry("5511922220000", EvolutionModels.GroupRole.MEMBER);
        assertThat(client.groupMembers("gx-abc", "1@g.us").complete()).isFalse();
        server.verify();
    }

    @Test
    void connectReturnsQrCode() {
        server.expect(requestTo(BASE + "/instance/connect/gx-abc"))
            .andRespond(withSuccess("{\"pairingCode\":null,\"code\":\"2@x\",\"base64\":\"data:image/png;base64,QQ==\",\"count\":1}",
                    MediaType.APPLICATION_JSON));
        var result = client.connect("gx-abc");
        assertThat(result.qrCodeDataUri()).isEqualTo("data:image/png;base64,QQ==");
        assertThat(result.alreadyConnected()).isFalse();
    }

    @Test
    void connectWhenAlreadyOpen() {
        server.expect(requestTo(BASE + "/instance/connect/gx-abc"))
            .andRespond(withSuccess("{\"instance\":{\"instanceName\":\"gx-abc\",\"state\":\"open\"}}", MediaType.APPLICATION_JSON));
        assertThat(client.connect("gx-abc").alreadyConnected()).isTrue();
    }

    @Test
    void fetchInstanceParsesOwnerAndState() {
        server.expect(requestTo(BASE + "/instance/fetchInstances?instanceName=gx-abc"))
            .andRespond(withSuccess("""
                [{"id":"e466","name":"gx-abc","connectionStatus":"open","ownerJid":"5511988887777@s.whatsapp.net",
                  "profileName":"Loja","token":"SECRET","disconnectionReasonCode":null}]""", MediaType.APPLICATION_JSON));
        var info = client.fetchInstance("gx-abc").orElseThrow();
        assertThat(info.state()).isEqualTo(ConnectionState.OPEN);
        assertThat(EvolutionModels.phoneFromJid(info.ownerJid())).isEqualTo("5511988887777");
        assertThat(info.profileName()).isEqualTo("Loja");
    }

    @Test
    void notFoundIsMappedAndDeleteIsIdempotent() {
        server.expect(requestTo(BASE + "/instance/connect/gx-nope"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                    .body("{\"status\":404,\"error\":\"Not Found\",\"response\":{\"message\":[\"does not exist\"]}}"));
        server.expect(requestTo(BASE + "/instance/delete/gx-nope"))
            .andExpect(method(HttpMethod.DELETE))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.connect("gx-nope"))
            .isInstanceOfSatisfying(EvolutionException.class, ex -> assertThat(ex.isNotFound()).isTrue());
        client.deleteInstance("gx-nope");
        server.verify();
    }

    @Test
    void fetchGroupsKeepsOnlyPublishableGroupsAndAdminRoles() {
        // Formato real da Evolution 2.3.7 (participantes identificados por LID, telefone em phoneNumber).
        server.expect(requestTo(BASE + "/group/fetchAllGroups/gx-abc?getParticipants=true"))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header("apikey", "global-key"))
            .andRespond(withSuccess("""
                [{"id":"120363001@g.us","subject":"Ofertas VIP","size":3,"announce":true,"isCommunity":false,
                  "participants":[
                    {"id":"111@lid","phoneNumber":"5511988887777@s.whatsapp.net","admin":"superadmin"},
                    {"id":"222@lid","phoneNumber":"5511900000002@s.whatsapp.net","admin":null},
                    {"id":"333@lid","phoneNumber":"","admin":"admin"}]},
                 {"id":"120363002@g.us","subject":"Comunidade","size":40,"announce":false,"isCommunity":true,
                  "participants":[]},
                 {"id":"120363003@g.us","subject":"Bate-papo","size":12,"announce":false,"isCommunity":false,
                  "participants":[{"id":"5511988887777@s.whatsapp.net","admin":"admin"}]}]""",
                    MediaType.APPLICATION_JSON));

        var groups = client.fetchGroups("gx-abc");

        assertThat(groups).extracting(EvolutionModels.GroupInfo::jid).containsExactly("120363001@g.us", "120363003@g.us");
        var vip = groups.getFirst();
        assertThat(vip.subject()).isEqualTo("Ofertas VIP");
        assertThat(vip.size()).isEqualTo(3);
        assertThat(vip.announce()).isTrue();
        assertThat(vip.roleOf("5511988887777")).isEqualTo(EvolutionModels.GroupRole.SUPERADMIN);
        assertThat(vip.roleOf("5511900000002")).isEqualTo(EvolutionModels.GroupRole.MEMBER);
        assertThat(vip.adminsByPhone()).hasSize(1); // admin sem telefone conhecido é ignorado
        assertThat(groups.get(1).roleOf("5511988887777")).isEqualTo(EvolutionModels.GroupRole.ADMIN);
        server.verify();
    }

    @Test
    void phoneFromJidHandlesDeviceSuffix() {
        assertThat(EvolutionModels.phoneFromJid("5511999990000:12@s.whatsapp.net")).isEqualTo("5511999990000");
        assertThat(EvolutionModels.phoneFromJid(null)).isNull();
    }
}
