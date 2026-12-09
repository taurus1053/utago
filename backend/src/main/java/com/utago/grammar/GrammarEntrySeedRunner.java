package com.utago.grammar;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * 서버 기동 시, 아직 목표치만큼 채워지지 않은 문법 레벨(N5~N1)을 AI로 채운다 —
 * GrammarPointBackfillRunner와 같은 "멱등적 소급 백필" 패턴. 레벨 하나당 여러 번의 배치
 * 호출이 들어갈 수 있는데(GrammarEntryService.generateForLevel 참고), 기동이 지나치게
 * 느려지지 않도록 **한 번 기동에 한 레벨만** 채우고 나머지는 다음 기동 때 이어서 처리한다.
 * (2026-10-10) 처음엔 "개수가 0이면 건너뛴다"였는데, 레벨당 목표 개수를 20개 고정에서
 * 레벨별 차등(N5 60~N1 150)으로 올리면서, 예전에 20개만 채워졌던 레벨이 영영 안 늘어나는
 * 문제가 생겨 "목표치 미만이면 계속 채운다"로 바꿨다.
 */
@Component
@RequiredArgsConstructor
public class GrammarEntrySeedRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(GrammarEntrySeedRunner.class);

    // 쉬운 레벨부터 채워서 초반 사용자가 바로 N5/N4 문법을 볼 수 있게 한다.
    private static final GrammarLevel[] ORDER = {
            GrammarLevel.N5, GrammarLevel.N4, GrammarLevel.N3, GrammarLevel.N2, GrammarLevel.N1
    };

    private final GrammarEntryRepository grammarEntryRepository;
    private final GrammarEntryService grammarEntryService;

    @Override
    public void run(String... args) {
        if (!grammarEntryService.isAvailable()) {
            log.info("[GrammarEntrySeedRunner] Claude API 미설정 — 문법 사전 시딩 건너뜀");
            return;
        }
        for (GrammarLevel level : ORDER) {
            long count = grammarEntryRepository.countByLevel(level);
            int target = grammarEntryService.targetFor(level);
            if (count >= target) {
                continue;
            }
            log.info("[GrammarEntrySeedRunner] {} 레벨 문법 사전이 목표치 미달({}/{})이라 생성 시작", level, count, target);
            grammarEntryService.generateForLevel(level);
            // 한 기동에 한 레벨만 — 나머지 미달 레벨은 다음 기동에서 이어서 처리된다.
            return;
        }
    }
}
