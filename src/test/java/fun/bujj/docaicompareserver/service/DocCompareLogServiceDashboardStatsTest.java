package fun.bujj.docaicompareserver.service;

import fun.bujj.docaicompareserver.mapper.DocCompareLogMapper;
import fun.bujj.docaicompareserver.mapper.DocFileRecordMapper;
import fun.bujj.docaicompareserver.mapper.PaperTaskMapper;
import fun.bujj.docaicompareserver.service.biz.DocCompareLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocCompareLogServiceDashboardStatsTest {

    @Mock
    private DocCompareLogMapper docCompareLogMapper;

    @Mock
    private DocFileRecordMapper docFileRecordMapper;

    @Mock
    private PaperTaskMapper paperTaskMapper;

    private DocCompareLogService service;

    @BeforeEach
    void setUp() {
        service = new DocCompareLogService(docFileRecordMapper, paperTaskMapper);
        ReflectionTestUtils.setField(service, "baseMapper", docCompareLogMapper);
    }

    @Test
    void dashboardStatsReturnExtendedZeroDefaultsWhenNotLoggedIn() {
        when(docFileRecordMapper.selectCount(null)).thenReturn(8L);
        when(docFileRecordMapper.selectWeeklyNewCount()).thenReturn(2L);

        Map<String, Object> stats = service.getDashboardData(null);

        assertEquals(0L, stats.get("weekly_compare_count"));
        assertEquals(0L, stats.get("weekly_high_risk_count"));
        assertEquals(0L, stats.get("total_compare_count"));
        assertEquals(0L, stats.get("report_generated_count"));
        assertEquals(Map.of("HIGH", 0L, "MEDIUM", 0L, "LOW", 0L), stats.get("risk_distribution"));
        assertEquals(List.of(), stats.get("seven_day_trend"));
        assertEquals(0L, stats.get("paper_total_count"));
        assertEquals(0L, stats.get("paper_processing_count"));
        assertEquals(0L, stats.get("paper_completed_count"));
        assertEquals(0L, stats.get("paper_failed_count"));
        assertEquals(BigDecimal.ZERO.setScale(1), stats.get("paper_avg_score"));
        assertEquals(8L, stats.get("total_docs"));
        assertEquals(2L, stats.get("weekly_new_docs"));
    }

    @Test
    void dashboardStatsMergeOwnerExtendedStats() {
        when(docCompareLogMapper.selectTodayStats("202203049217")).thenReturn(Map.of(
                "today_count", 3L,
                "avg_sim", new BigDecimal("0.822"),
                "high_risk_count", 1L));
        when(docCompareLogMapper.selectYesterdayStats("202203049217")).thenReturn(Map.of(
                "yesterday_count", 2L,
                "yesterday_avg_sim", new BigDecimal("0.700")));
        when(docCompareLogMapper.selectEfficiencyStats("202203049217")).thenReturn(Map.of(
                "avg_time", 1500.0,
                "total_saved_hours", new BigDecimal("4.5")));
        when(docCompareLogMapper.selectWeeklyStats("202203049217")).thenReturn(Map.of(
                "weekly_compare_count", 9L,
                "weekly_high_risk_count", 2L));
        when(docCompareLogMapper.selectTotalStats("202203049217")).thenReturn(Map.of(
                "total_compare_count", 20L,
                "report_generated_count", 12L));
        when(docCompareLogMapper.selectRiskDistribution("202203049217")).thenReturn(Map.of(
                "HIGH", 2L,
                "MEDIUM", 5L,
                "LOW", 13L));
        List<Map<String, Object>> trend = List.of(
                Map.of("date", "2026-06-01", "count", 1L, "avg_sim_percent", new BigDecimal("77.5"), "high_risk_count", 0L),
                Map.of("date", "2026-06-02", "count", 2L, "avg_sim_percent", new BigDecimal("83.1"), "high_risk_count", 1L));
        when(docCompareLogMapper.selectSevenDayTrend("202203049217")).thenReturn(trend);
        when(paperTaskMapper.selectDashboardStats("202203049217")).thenReturn(Map.of(
                "paper_total_count", 6L,
                "paper_processing_count", 1L,
                "paper_completed_count", 4L,
                "paper_failed_count", 1L,
                "paper_avg_score", new BigDecimal("86.3")));
        when(docFileRecordMapper.selectCount(null)).thenReturn(18L);
        when(docFileRecordMapper.selectWeeklyNewCount()).thenReturn(4L);

        Map<String, Object> stats = service.getDashboardData(" 202203049217 ");

        assertEquals(9L, stats.get("weekly_compare_count"));
        assertEquals(2L, stats.get("weekly_high_risk_count"));
        assertEquals(20L, stats.get("total_compare_count"));
        assertEquals(12L, stats.get("report_generated_count"));
        assertEquals(Map.of("HIGH", 2L, "MEDIUM", 5L, "LOW", 13L), stats.get("risk_distribution"));
        assertEquals(trend, stats.get("seven_day_trend"));
        assertEquals(6L, stats.get("paper_total_count"));
        assertEquals(1L, stats.get("paper_processing_count"));
        assertEquals(4L, stats.get("paper_completed_count"));
        assertEquals(1L, stats.get("paper_failed_count"));
        assertEquals(new BigDecimal("86.3"), stats.get("paper_avg_score"));
        assertEquals(18L, stats.get("total_docs"));
        assertEquals(4L, stats.get("weekly_new_docs"));

        verify(docCompareLogMapper).selectWeeklyStats("202203049217");
        verify(docCompareLogMapper).selectTotalStats("202203049217");
        verify(docCompareLogMapper).selectRiskDistribution("202203049217");
        verify(docCompareLogMapper).selectSevenDayTrend("202203049217");
        verify(paperTaskMapper).selectDashboardStats("202203049217");
        assertTrue(stats.containsKey("count_change_percent"));
    }
}
