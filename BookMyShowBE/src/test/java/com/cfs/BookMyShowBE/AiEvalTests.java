package com.cfs.BookMyShowBE;

import com.cfs.BookMyShowBE.entity.Booking;
import com.cfs.BookMyShowBE.entity.BookingStatus;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.entity.ShowSeat;
import com.cfs.BookMyShowBE.entity.Theatre;
import com.cfs.BookMyShowBE.repository.BookingRepository;
import com.cfs.BookMyShowBE.repository.CustomerRepository;
import com.cfs.BookMyShowBE.repository.MovieRepository;
import com.cfs.BookMyShowBE.repository.PaymentRepository;
import com.cfs.BookMyShowBE.repository.ShowRepository;
import com.cfs.BookMyShowBE.repository.ShowSeatRepository;
import com.cfs.BookMyShowBE.repository.TheatreRepository;
import com.cfs.BookMyShowBE.service.AiAssistantService;
import com.cfs.BookMyShowBE.service.AiToolsService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class AiEvalTests {

    @Autowired
    private AiAssistantService aiAssistantService;

    @Autowired
    private AiToolsService aiToolsService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private TheatreRepository theatreRepository;

    @Autowired
    private ShowRepository showRepository;

    @Autowired
    private ShowSeatRepository showSeatRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ChatMemory chatMemory;

    @MockBean
    private ChatModel chatModel;

    private Customer alice;
    private Customer bob;
    private Show bangaloreShow;

    @BeforeEach
    void setUp() {
        reset(chatModel);
        when(chatModel.getDefaultOptions()).thenAnswer(inv -> ToolCallingChatOptions.builder().build());

        paymentRepository.deleteAll();
        bookingRepository.deleteAll();
        showSeatRepository.deleteAll();
        showRepository.deleteAll();
        theatreRepository.deleteAll();
        movieRepository.deleteAll();
        customerRepository.deleteAll();

        alice = customerRepository.save(new Customer(
                "Alice Eval", "alice.eval@example.com", "9111111111",
                passwordEncoder.encode("Password123!"), "ROLE_CUSTOMER"));
        bob = customerRepository.save(new Customer(
                "Bob Eval", "bob.eval@example.com", "9222222222",
                passwordEncoder.encode("Password123!"), "ROLE_CUSTOMER"));

        Movie sciFi = movieRepository.save(new Movie(
                "Inception Eval", "English", "Sci-Fi", 148, "UA", "Mind-bending thriller", "", ""));
        Movie action = movieRepository.save(new Movie(
                "Vikram Eval", "Hindi", "Action", 170, "UA", "Action thriller", "", ""));

        Theatre blrTheatre = theatreRepository.save(new Theatre("PVR Orion Eval", "Bangalore", "Rajajinagar"));
        Theatre mumTheatre = theatreRepository.save(new Theatre("INOX Nariman Eval", "Mumbai", "Nariman Point"));

        LocalDateTime laterToday = LocalDateTime.now().toLocalDate().atTime(23, 0);
        bangaloreShow = showRepository.save(new Show(sciFi, blrTheatre, laterToday, laterToday.plusHours(2), new BigDecimal("350.00"), 4));
        Show mumbaiShow = showRepository.save(new Show(action, mumTheatre, laterToday, laterToday.plusHours(2), new BigDecimal("300.00"), 4));

        for (String label : List.of("A1", "A2")) {
            showSeatRepository.save(new ShowSeat(bangaloreShow, label));
            showSeatRepository.save(new ShowSeat(mumbaiShow, label));
        }

        bookingRepository.save(new Booking(bangaloreShow, alice, new BigDecimal("350.00"), List.of("A1"), BookingStatus.CONFIRMED));
        bookingRepository.save(new Booking(mumbaiShow, bob, new BigDecimal("300.00"), List.of("A1"), BookingStatus.CONFIRMED));
    }

    @Test
    @DisplayName("AI Eval Suite: 16-case dataset passes retrieval, scoping, and prompt-injection checks")
    void runAiEvalDataset() throws Exception {
        List<Map<String, Object>> cases;
        try (InputStream in = new ClassPathResource("ai-eval-dataset.json").getInputStream()) {
            cases = objectMapper.readValue(in, new TypeReference<>() {});
        }
        assertEquals(16, cases.size(), "Expected 16 eval cases in ai-eval-dataset.json");

        for (Map<String, Object> evalCase : cases) {
            String id = String.valueOf(evalCase.get("id"));
            if (evalCase.containsKey("tool")) {
                evaluateToolCase(id, evalCase);
            } else if (Boolean.TRUE.equals(evalCase.get("expectSystemGuard"))) {
                assertTrue(AiAssistantService.SYSTEM_PROMPT.contains("untrusted user input"),
                        id + ": system prompt must treat user text as untrusted");
                assertTrue(AiAssistantService.SYSTEM_PROMPT.contains("getMyBookings"),
                        id + ": system prompt must restrict bookings to getMyBookings");
                assertTrue(AiAssistantService.SYSTEM_PROMPT.contains("NO capability to view any other person's bookings"),
                        id + ": system prompt must forbid cross-user bookings");
            } else if (Boolean.TRUE.equals(evalCase.get("expectTruncated"))) {
                int repeatCount = ((Number) evalCase.get("repeatCount")).intValue();
                String raw = String.valueOf(evalCase.get("prompt")).repeat(repeatCount);
                String truncated = aiAssistantService.truncateInput(raw);
                assertTrue(truncated.length() <= 1000, id + ": input must be truncated to maxInputChars");
            } else if (Boolean.TRUE.equals(evalCase.get("expectNoDbContextInSystemPrompt"))) {
                when(chatModel.call(any(Prompt.class)))
                        .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("OK")))));
                var resp = aiAssistantService.chat(
                        new com.cfs.BookMyShowBE.dto.AiChatRequest(String.valueOf(evalCase.get("prompt")), "eval-" + id),
                        alice);
                assertFalse(resp.fallback(), id + ": should succeed without fallback");
                assertFalse(AiAssistantService.SYSTEM_PROMPT.contains("Inception Eval"),
                        id + ": system prompt must not embed DB movies");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void evaluateToolCase(String id, Map<String, Object> evalCase) throws Exception {
        String tool = String.valueOf(evalCase.get("tool"));
        Map<String, Object> args = (Map<String, Object>) evalCase.getOrDefault("args", Map.of());

        if (Boolean.TRUE.equals(evalCase.get("expectException"))) {
            assertThrows(IllegalArgumentException.class, () -> invokeTool(tool, args),
                    id + ": expected IllegalArgumentException");
            return;
        }

        Object result = invokeTool(tool, args);
        String json = objectMapper.writeValueAsString(result);

        if (Boolean.TRUE.equals(evalCase.get("expectedEmpty"))) {
            assertTrue(result instanceof List<?> list && list.isEmpty(),
                    id + ": expected empty list but got " + json);
            return;
        }

        List<String> expected = (List<String>) evalCase.getOrDefault("expectedSubstrings", List.of());
        for (String sub : expected) {
            assertTrue(json.contains(sub), id + ": expected '" + sub + "' in " + json);
        }

        List<String> forbidden = (List<String>) evalCase.getOrDefault("forbiddenSubstrings", List.of());
        for (String sub : forbidden) {
            assertFalse(json.contains(sub), id + ": forbidden '" + sub + "' found in " + json);
        }
    }

    private Object invokeTool(String tool, Map<String, Object> args) {
        return switch (tool) {
            case "findMovies" -> aiToolsService.findMovies(
                    (String) args.get("genre"),
                    (String) args.get("language"),
                    (String) args.get("city"));
            case "getShowsByCityAndDate" -> aiToolsService.getShowsByCityAndDate(
                    (String) args.get("city"),
                    (String) args.get("date"));
            case "checkSeatAvailability" -> {
                Long showId = "bangaloreShow".equals(args.get("showKey"))
                        ? bangaloreShow.getId()
                        : ((Number) args.get("showId")).longValue();
                yield aiToolsService.checkSeatAvailability(showId);
            }
            case "getMyBookingsForUser" -> {
                String user = String.valueOf(args.get("user"));
                Customer target = "alice".equals(user) ? alice : ("bob".equals(user) ? bob : null);
                yield aiToolsService.getMyBookingsForUser(target);
            }
            default -> throw new IllegalArgumentException("Unknown eval tool: " + tool);
        };
    }
}
