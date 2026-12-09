package com.onip.facm01.agent;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IdentifiersTest {

    @Test
    void emailsAreLowercasedAndValidated() {
        assertThat(Identifiers.normalize(" Agent.Un@Onip.CD ")).isEqualTo("agent.un@onip.cd");
        assertThat(Identifiers.isEmail("agent.un@onip.cd")).isTrue();
        assertThat(Identifiers.isEmail(Identifiers.normalize("pas-un-email"))).isFalse();
        assertThat(Identifiers.normalize(null)).isEmpty();
    }

    @Test
    void matriculesAreRecognisedInAnyForm() {
        assertThat(Identifiers.matricule("ONIP-00012")).isEqualTo("ONIP-00012");
        assertThat(Identifiers.matricule("onip12")).isEqualTo("ONIP-00012");
        assertThat(Identifiers.matricule(" ONIP 12 ")).isEqualTo("ONIP-00012");
        assertThat(Identifiers.matricule("0812345678")).isNull();
        assertThat(Identifiers.matricule("a@b.cd")).isNull();
    }
}
