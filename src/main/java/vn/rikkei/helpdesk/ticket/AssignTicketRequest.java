package vn.rikkei.helpdesk.ticket;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Yêu cầu phân công người phụ trách cho ticket. */
public record AssignTicketRequest(
        @NotBlank(message = "assignee là bắt buộc")
        @Email(message = "assignee phải đúng định dạng email") String assignee) {
}
