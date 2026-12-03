package vn.rikkei.helpdesk.ticket;

import java.util.Map;

/** Thống kê số lượng ticket theo trạng thái và mức ưu tiên. */
public record TicketStatsResponse(
        long total,
        Map<String, Long> byStatus,
        Map<String, Long> byPriority) {
}
