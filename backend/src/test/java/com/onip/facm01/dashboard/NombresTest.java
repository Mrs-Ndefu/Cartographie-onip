package com.onip.facm01.dashboard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NombresTest {

    @Test
    void grandsNombresAbreges() {
        assertThat(Nombres.compact(0)).isEqualTo("0");
        assertThat(Nombres.compact(950)).isEqualTo("950");
        assertThat(Nombres.compact(1_000)).isEqualTo("1 K");
        assertThat(Nombres.compact(1_234)).isEqualTo("1,2 K");
        assertThat(Nombres.compact(25_430)).isEqualTo("25,4 K");
        assertThat(Nombres.compact(250_400)).isEqualTo("250 K");
        assertThat(Nombres.compact(999_950)).isEqualTo("1 M");
        assertThat(Nombres.compact(1_234_567)).isEqualTo("1,2 M");
        assertThat(Nombres.compact(100_000_000)).isEqualTo("100 M");
        assertThat(Nombres.compact(1_500_000_000L)).isEqualTo("1,5 Md");
    }

    @Test
    void nombresExactsAvecEspaces() {
        assertThat(Nombres.exact(950)).isEqualTo("950");
        assertThat(Nombres.exact(25_430)).isEqualTo("25 430");
        assertThat(Nombres.exact(1_234_567)).isEqualTo("1 234 567");
    }
}
