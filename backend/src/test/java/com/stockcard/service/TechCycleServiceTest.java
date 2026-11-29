package com.stockcard.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.entity.TechCycle;
import com.stockcard.entity.TechCyclePhase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

@DataJpaTest
@Import(TechCycleService.class)
class TechCycleServiceTest {

    @Autowired
    TechCycleService service;

    @Autowired
    TestEntityManager em;

    private TechCycle cycle(String name) {
        TechCycle c = new TechCycle();
        c.setName(name);
        return service.createCycle(c);
    }

    private TechCyclePhase phase(String title) {
        TechCyclePhase p = new TechCyclePhase();
        p.setTitle(title);
        p.setStartYear(2026);
        p.setEndYear(2027);
        return p;
    }

    @Test
    void deletingACycleRemovesItsPhases() {
        TechCycle ai = cycle("AI");
        service.createPhase(ai.getId(), phase("boom")).orElseThrow();

        service.deleteCycle(ai.getId());
        // Phases are removed by the database (ON DELETE CASCADE), i.e. when the cycle delete is flushed.
        em.flush();
        em.clear();

        assertThat(service.getPhases(ai.getId())).isEmpty();
    }

    @Test
    void phasesCannotBeCreatedUnderAMissingCycle() {
        assertThat(service.createPhase(999L, phase("orphan"))).isEmpty();
    }

    @Test
    void aPhaseIsOnlyDeletedThroughItsOwnCycle() {
        TechCycle ai = cycle("AI");
        TechCycle ev = cycle("EV");
        TechCyclePhase p = service.createPhase(ai.getId(), phase("boom")).orElseThrow();

        assertThat(service.deletePhase(ev.getId(), p.getId())).isFalse();
        assertThat(service.getPhases(ai.getId())).hasSize(1);

        assertThat(service.deletePhase(ai.getId(), p.getId())).isTrue();
        assertThat(service.getPhases(ai.getId())).isEmpty();
    }
}
