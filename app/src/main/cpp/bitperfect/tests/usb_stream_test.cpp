// Host tests for usb_stream.h, ported from Mornye's Rust tests
// (descriptors.rs PacketClock, framing.rs). Build with any C++17 compiler:
//   g++ -std=c++17 -I.. usb_stream_test.cpp -o usb_stream_test && ./usb_stream_test
#include "usb_stream.h"

#include <cstdio>
#include <cstdlib>
#include <vector>

using namespace usbaudio;

static int failures = 0;
#define EXPECT(cond)                                                       \
    do {                                                                   \
        if (!(cond)) {                                                     \
            std::printf("FAILED %s:%d: %s\n", __FILE__, __LINE__, #cond); \
            failures++;                                                    \
        }                                                                  \
    } while (0)

static Format format(Encoding encoding, int subslot) {
    Format f;
    f.sampleRate = 176400;
    f.channels = 2;
    f.bits = 24;
    f.subslot = subslot;
    f.encoding = encoding;
    return f;
}

static void fractionalRatesDoNotDrift() {
    const struct { uint32_t rate, interval; int packets; } cases[] = {
        {44100, 125, 8000}, {88200, 1000, 1000}, {176400, 125, 8000}, {352800, 125, 8000}, {384000, 125, 8000}};
    for (auto c : cases) {
        PacketClock clock(c.rate, c.interval);
        size_t sum = 0;
        for (int i = 0; i < c.packets; ++i) sum += clock.next();
        EXPECT(sum == c.rate);
    }
}

static void invalidFeedbackCannotOverrunEndpoint() {
    PacketClock clock(48000, 125);
    uint8_t high[4] = {255, 255, 255, 255};
    uint8_t zero[4] = {0, 0, 0, 0};
    EXPECT(clock.feedback(high, 4, true, 125) == Feedback::Unusable);
    EXPECT(clock.feedback(zero, 4, true, 125) == Feedback::Unusable);
    uint32_t six = 6u << 16;
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&six), 4, true, 125) == Feedback::Good);
    EXPECT(clock.layoutShift() == 0);
    EXPECT(clock.next() == 6);
}

static void threeByteFeedbackReadsAsTenFourteen() {
    PacketClock clock(44100, 1000);
    const uint32_t value = static_cast<uint32_t>(44.1 * 16384);
    const uint8_t bytes[3] = {static_cast<uint8_t>(value), static_cast<uint8_t>(value >> 8),
                              static_cast<uint8_t>(value >> 16)};
    EXPECT(clock.feedback(bytes, 3, false, 1000) == Feedback::Good);
    EXPECT(clock.layoutShift() == 0);
}

static void otherFixedPointLayoutIsRescaledOnce() {
    PacketClock clock(48000, 125);
    // 10.14 sent in four bytes reads as a quarter of the true value. A clock
    // stuck at a quarter of the rate looks the same, so it is not followed yet.
    uint32_t value = static_cast<uint32_t>(6.06 * 16384);
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::Unverified);
    EXPECT(clock.layoutShift() == 2);
    EXPECT(clock.next() == 6);
    // The clock read back right: the layout is followed.
    clock.trustLayout();
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::Good);
    size_t sum = 0;
    for (int i = 0; i < 100; ++i) sum += clock.next();
    EXPECT(sum >= 605);
    // Once fixed, a value that only fits another factor is not followed.
    value = 6u << 16;
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::Unusable);
}

static void clockAtTwiceTheRateIsNeverFollowedUnconfirmed() {
    // Asked for 48 kHz, still at 96 kHz: reads as twice nominal.
    PacketClock clock(48000, 125);
    uint32_t value = 12u << 16;
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::Unverified);
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::Unverified);
}

static void otherRateFamilyIsReported() {
    PacketClock at48(48000, 125);
    uint32_t value = static_cast<uint32_t>(5.5125 * 65536); // 44.1 kHz in 125 us
    EXPECT(at48.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::WrongFamily);
    EXPECT(at48.next() == 6); // Never followed.
    PacketClock at441(44100, 125);
    value = 6u << 16; // 48 kHz
    EXPECT(at441.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::WrongFamily);
    // Seen through a layout factor too.
    value = 6u << 14;
    EXPECT(at441.feedback(reinterpret_cast<uint8_t *>(&value), 4, true, 125) == Feedback::WrongFamily);
}

static void packetsNeverExceedTheEndpoint() {
    PacketClock clock(48000, 125);
    uint32_t fast = static_cast<uint32_t>(6.1 * 65536);
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&fast), 4, true, 125) == Feedback::Good);
    size_t sum = 0;
    for (int i = 0; i < 1000; ++i) {
        const size_t frames = clock.next(6);
        EXPECT(frames <= 6);
        sum += frames;
    }
    EXPECT(sum == 6000);
    // What did not fit is carried, but never more than one packet of it.
    PacketClock small(48000, 125);
    EXPECT(small.next(4) == 4);
    EXPECT(small.next(4) == 4);
    EXPECT(small.next(4) == 4);
    EXPECT(small.next() == 10);
}

static void dopMarkersAlternateAcrossTransfersAndUnderruns() {
    uint8_t marker = 5;
    std::vector<uint8_t> first = {1, 2, 0, 3, 4, 0};
    finishTransfer(first.data(), first.size(), 6, format(Encoding::Dop, 3), marker);
    EXPECT((first == std::vector<uint8_t>{1, 2, 5, 3, 4, 5}));
    std::vector<uint8_t> second(12, 0);
    finishTransfer(second.data(), second.size(), 0, format(Encoding::Dop, 3), marker);
    EXPECT((second == std::vector<uint8_t>{0x69, 0x69, 0xfa, 0x69, 0x69, 0xfa, 0x69, 0x69, 5, 0x69, 0x69, 5}));
    EXPECT(marker == 0xfa);
}

static void dop32PaddingAndChannelMarkersMatch() {
    uint8_t marker = 5;
    std::vector<uint8_t> data = {0, 1, 2, 0, 0, 3, 4, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    finishTransfer(data.data(), data.size(), 8, format(Encoding::Dop, 4), marker);
    EXPECT((data == std::vector<uint8_t>{0, 1, 2, 5, 0, 3, 4, 5, 0, 0x69, 0x69, 0xfa, 0, 0x69, 0x69, 0xfa}));
}

static void nativeDsdAndPcmKeepOriginalDataAndUseDifferentSilence() {
    const struct { Encoding encoding; uint8_t silence; } cases[] = {
        {Encoding::Pcm, 0}, {Encoding::DsdBe, 0x69}, {Encoding::DsdLe, 0x69}};
    for (auto c : cases) {
        uint8_t marker = 5;
        std::vector<uint8_t> bytes = {1, 2, 3, 4, 5, 6, 7, 8, 255, 255, 255, 255, 255, 255, 255, 255};
        finishTransfer(bytes.data(), bytes.size(), 8, format(c.encoding, 4), marker);
        for (int i = 0; i < 8; ++i) EXPECT(bytes[i] == i + 1);
        for (int i = 8; i < 16; ++i) EXPECT(bytes[i] == c.silence);
    }
}

static void ringBufferWrapAroundAndClear() {
    RingBuffer rb(16);
    const uint8_t a[12] = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
    EXPECT(rb.write(a, 12) == 12);
    EXPECT(rb.size() == 12);
    EXPECT(rb.freeSpace() == 4);
    uint8_t out[8] = {};
    EXPECT(rb.read(out, 8) == 8);
    for (int i = 0; i < 8; ++i) EXPECT(out[i] == i + 1);
    const uint8_t b[12] = {13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24};
    EXPECT(rb.write(b, 12) == 12);
    EXPECT(rb.size() == 16);
    uint8_t full[16] = {};
    EXPECT(rb.read(full, 16) == 16);
    for (int i = 0; i < 16; ++i) EXPECT(full[i] == i + 9);
    rb.clear();
    EXPECT(rb.size() == 0);
    EXPECT(rb.freeSpace() == 16);
}

static void primeTargetCoversInFlightWindow() {
    const uint32_t rates[] = {44100, 96000, 192000, 352800, 384000};
    const size_t frames[] = {4, 6, 8};
    for (uint32_t rate : rates) {
        for (size_t frame : frames) {
            const size_t oneSecond = static_cast<size_t>(rate) * frame;
            const size_t rawCap = std::clamp<size_t>(oneSecond, 768 * 1024, 2 * 1024 * 1024);
            const size_t capacity = (rawCap / frame) * frame;
            EXPECT(capacity % frame == 0);
            const size_t primeTarget = std::min(
                capacity / 2,
                std::max<size_t>(static_cast<size_t>(rate) * frame / 4, 16384)
            ) / frame * frame;
            const size_t inFlightMaxSlots = (static_cast<size_t>(rate) * (kTargetTransferSlots * 4) / 1000) * frame;
            EXPECT(primeTarget >= inFlightMaxSlots);
        }
    }
}

static void completedPacketsAdvanceOnlyContiguousMusic() {
    MusicCompletions completions;
    completions.restart(7, 0);
    EXPECT(completions.complete({7, 4, 4}, 4));
    EXPECT(completions.frames() == 0);
    EXPECT(completions.complete({7, 0, 4}, 2)); // Short first packet.
    EXPECT(completions.frames() == 2);
    EXPECT(completions.complete({7, 8, 0}, 12)); // Inserted silence.
    EXPECT(completions.frames() == 2);
    EXPECT(completions.complete({7, 2, 2}, 2));
    EXPECT(completions.frames() == 8);
}

static void pauseAndRecoveryReserveOnlyUnresolvedFrames() {
    MusicCompletions completions;
    completions.restart(1, 0);
    EXPECT(completions.complete({1, 4, 4}, 4));
    EXPECT(completions.complete({1, 0, 4}, 0)); // Cancelled after settling.
    completions.nextAttempt(2);
    EXPECT(completions.complete({1, 0, 4}, 4)); // Late callback.
    EXPECT(completions.frames() == 0);
    EXPECT(completions.unresolvedPrefix(0, 20) == 4);
    EXPECT(completions.firstUnresolved(4) == 8);
    EXPECT(completions.complete({2, 0, 4}, 4));
    EXPECT(completions.frames() == 8);
    completions.restart(3, 0); // Seek.
    EXPECT(completions.complete({2, 0, 4}, 4));
    EXPECT(completions.frames() == 0);
}

static void ringRetainsDataUntilCompletion() {
    RingBuffer bytes(8);
    uint8_t data[] = {0, 1, 2, 3, 4, 5, 6, 7};
    uint8_t packet[4] = {};
    EXPECT(bytes.write(data, 8) == 8);
    EXPECT(bytes.peek(packet, 4, 4) == 4);
    EXPECT(packet[0] == 4 && packet[3] == 7);
    EXPECT(bytes.freeSpace() == 0); // A failed submit leaves the reservation readable.
    EXPECT(bytes.peek(packet, 4) == 4);
    EXPECT(packet[0] == 0 && packet[3] == 3);
    bytes.consume(4);
    EXPECT(bytes.write(data, 4) == 4);
    EXPECT(bytes.peek(packet, 4, 2) == 4);
    EXPECT(packet[0] == 6 && packet[1] == 7 && packet[2] == 0 && packet[3] == 1);
}

static void handoffKeepsUnresolvedFramesAfterDisconnectOrTimeout() {
    MusicCompletions completions;
    completions.restart(12, 0);
    EXPECT(completions.complete({12, 0, 3}, 3));
    // The next packet received no completion before disconnect or the
    // cancellation deadline. A later completion cannot cover that gap.
    EXPECT(completions.complete({12, 7, 3}, 3));
    EXPECT(completions.frames() == 3);
    EXPECT(completions.unresolvedPrefix(3, 7) == 4);
    completions.restart(13, 0);
    EXPECT(completions.complete({12, 3, 4}, 4));
    EXPECT(completions.frames() == 0);
}

static void uac2RangeHonorsStepResolution() {
    auto packU32 = [](std::vector<uint8_t> &out, uint32_t v) {
        out.push_back(static_cast<uint8_t>(v));
        out.push_back(static_cast<uint8_t>(v >> 8));
        out.push_back(static_cast<uint8_t>(v >> 16));
        out.push_back(static_cast<uint8_t>(v >> 24));
    };
    // Subrange 1: stepped 48000..192000 step 48000; subrange 2: discrete 44100.
    std::vector<uint8_t> block = {2, 0};
    packU32(block, 48000); packU32(block, 192000); packU32(block, 48000);
    packU32(block, 44100); packU32(block, 44100); packU32(block, 0);
    EXPECT(uac2RangeOffers(block.data(), block.size(), 44100));
    EXPECT(uac2RangeOffers(block.data(), block.size(), 48000));
    EXPECT(uac2RangeOffers(block.data(), block.size(), 96000));
    EXPECT(uac2RangeOffers(block.data(), block.size(), 192000));
    EXPECT(!uac2RangeOffers(block.data(), block.size(), 88200));
    EXPECT(!uac2RangeOffers(block.data(), block.size(), 176400));
    EXPECT(!uac2RangeOffers(block.data(), block.size(), 384000));
    // Continuous range (res == 0) accepts any rate between low and high.
    std::vector<uint8_t> continuous = {1, 0};
    packU32(continuous, 44100); packU32(continuous, 96000); packU32(continuous, 0);
    EXPECT(uac2RangeOffers(continuous.data(), continuous.size(), 88200));
    EXPECT(!uac2RangeOffers(continuous.data(), continuous.size(), 192000));
}

static void unverifiedRescaledFeedbackFallsBackToNominalWithoutHidingWrongFamily() {
    PacketClock clock(48000, 125);
    uint32_t shifted = static_cast<uint32_t>(6.0 * 16384);
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&shifted), 4, true, 125) == Feedback::Unverified);
    clock.ignoreUnverifiedFeedback();
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&shifted), 4, true, 125) == Feedback::Ignored);
    EXPECT(clock.next() == 6);
    uint32_t wrongFamily = static_cast<uint32_t>(5.5125 * 65536); // 44.1 kHz
    EXPECT(clock.feedback(reinterpret_cast<uint8_t *>(&wrongFamily), 4, true, 125) == Feedback::WrongFamily);
}

static void completionWindowHandlesOver512ScatteredGaps() {
    MusicCompletions completions;
    completions.restart(1, 0);
    // Complete 700 non-adjacent ranges (> old 512 cap, well within 32 x 32 = 1024) leaving odd slots missing.
    for (uint64_t i = 1; i <= 700; ++i) {
        EXPECT(completions.complete({1, i * 20, 10}, 10));
    }
    EXPECT(completions.frames() == 0);
    // Fill all leading gaps and verify contiguous confirmation advances cleanly.
    for (uint64_t i = 0; i <= 700; ++i) {
        EXPECT(completions.complete({1, i * 20 + 10, 10}, 10));
    }
    EXPECT(completions.complete({1, 0, 10}, 10));
    EXPECT(completions.frames() == 701 * 20);
}

static void ringControllerStartsConservativePromotesAndLocksCeilingOnFault() {
    // 1. Fresh host starts at 16 slots and promotes 16 -> 24 -> 32 on clean playback.
    TransferRingController fresh(kTargetTransferSlots);
    EXPECT(fresh.active() == 16);
    EXPECT(fresh.ceiling() == 32);
    EXPECT(!fresh.probing());
    EXPECT(fresh.maybePromote());
    EXPECT(fresh.active() == 24 && fresh.probing());
    fresh.confirmProbe();
    EXPECT(!fresh.probing());
    EXPECT(fresh.maybePromote());
    EXPECT(fresh.active() == 32 && fresh.probing());
    fresh.confirmProbe();
    EXPECT(!fresh.maybePromote());
    EXPECT(fresh.active() == 32);

    // 2. Promotion probe rollback restores previous tier and locks ceiling ONLY for current-epoch URBs,
    // and additional in-flight URBs from that same rejected probe do not cascade further step-downs.
    TransferRingController probeFail(kTargetTransferSlots);
    const uint64_t prePromoteEpoch = probeFail.epoch();
    EXPECT(probeFail.maybePromote());
    const uint64_t probeEpoch = probeFail.epoch();
    EXPECT(probeFail.active() == 24 && probeFail.probing());
    EXPECT(probeEpoch > prePromoteEpoch);
    EXPECT(probeFail.onFault(probeEpoch)); // true = rolled back promotion probe
    EXPECT(probeFail.active() == 16 && probeFail.ceiling() == 16 && !probeFail.probing());
    EXPECT(probeFail.onFault(probeEpoch)); // still part of the same rejected probe -> no cascade to 12
    EXPECT(probeFail.active() == 16 && probeFail.ceiling() == 16);
    EXPECT(!probeFail.maybePromote());

    // 2b. Fault from a stale pre-promotion URB during probing steps down below the old tier (not a probe blame).
    TransferRingController staleFault(kTargetTransferSlots);
    const uint64_t oldEpoch = staleFault.epoch();
    EXPECT(staleFault.maybePromote());
    EXPECT(staleFault.active() == 24 && staleFault.probing());
    EXPECT(!staleFault.onFault(oldEpoch)); // false = old 16-slot tier itself faulted -> 12
    EXPECT(staleFault.active() == 12 && staleFault.ceiling() == 12 && !staleFault.probing());

    // 2c. Multiple in-flight URBs from an already-stepped-down epoch do not cascade 16 -> 12 -> 8 -> 6.
    TransferRingController burst(kTargetTransferSlots);
    const uint64_t initialEpoch = burst.epoch();
    EXPECT(!burst.onFault(initialEpoch));
    EXPECT(burst.active() == 12 && burst.ceiling() == 12);
    EXPECT(!burst.onFault(initialEpoch)); // stale epoch ignored
    EXPECT(burst.active() == 12 && burst.ceiling() == 12);
    EXPECT(!burst.onFault(initialEpoch)); // stale epoch ignored
    EXPECT(burst.active() == 12 && burst.ceiling() == 12);
    // A fault from the new 12-slot epoch DOES step down to 8.
    EXPECT(!burst.onFault(burst.epoch()));
    EXPECT(burst.active() == 8 && burst.ceiling() == 8);

    // 3. Constrained host steps down 16 -> 12 -> 8 -> 6 and stays locked at each step.
    TransferRingController tight(kTargetTransferSlots);
    EXPECT(!tight.onFault());
    EXPECT(tight.active() == 12 && tight.ceiling() == 12);
    EXPECT(!tight.onFault());
    EXPECT(tight.active() == 8 && tight.ceiling() == 8);
    EXPECT(!tight.onFault());
    EXPECT(tight.active() == 6 && tight.ceiling() == 6);
    EXPECT(!tight.onFault());
    EXPECT(tight.active() == 6 && tight.ceiling() == 6);
    EXPECT(!tight.maybePromote());

    // 4. Seeded host-learned ceiling opens directly at the proven depth and never promotes past it.
    TransferRingController seeded(kTargetTransferSlots, 8);
    EXPECT(seeded.active() == 8 && seeded.ceiling() == 8);
    EXPECT(!seeded.maybePromote());

    // 5. Submit ring cap locks both active and ceiling.
    TransferRingController capped(kTargetTransferSlots);
    capped.onSubmitCap(10);
    EXPECT(capped.active() == 10 && capped.ceiling() == 10 && !capped.probing());
    EXPECT(!capped.maybePromote());
}

static void applyPcmGainIsBitExactAtUnityAndScalesAllWidthsCleanly() {
    // 1. Unity gain bypasses untouched across 16/24/32-bit PCM.
    Format fmt16{44100, 2, 16, 2, Encoding::Pcm};
    uint8_t buf16[4] = {0x34, 0x12, 0x00, 0x80}; // 0x1234, -32768
    uint8_t orig16[4];
    std::memcpy(orig16, buf16, sizeof(buf16));
    float current = 1.0f;
    applyPcmGain(buf16, sizeof(buf16), fmt16, 1.0f, current, 0.01f);
    EXPECT(std::memcmp(buf16, orig16, sizeof(buf16)) == 0);
    EXPECT(current == 1.0f);

    // 2. 16-bit half gain with immediate step.
    current = 0.5f;
    applyPcmGain(buf16, sizeof(buf16), fmt16, 0.5f, current, 1.0f);
    const int16_t s0 = static_cast<int16_t>(static_cast<uint16_t>(buf16[0]) | (static_cast<uint16_t>(buf16[1]) << 8));
    const int16_t s1 = static_cast<int16_t>(static_cast<uint16_t>(buf16[2]) | (static_cast<uint16_t>(buf16[3]) << 8));
    EXPECT(s0 == 0x091A);
    EXPECT(s1 == -16384);

    // 3. 24-bit packed LE scaling (positive and negative).
    Format fmt24{48000, 2, 24, 3, Encoding::Pcm};
    uint8_t buf24[6] = {0x00, 0x00, 0x40, 0x00, 0x00, 0xC0}; // +4194304, -4194304
    current = 0.5f;
    applyPcmGain(buf24, sizeof(buf24), fmt24, 0.5f, current, 1.0f);
    EXPECT(buf24[0] == 0x00 && buf24[1] == 0x00 && buf24[2] == 0x20);
    EXPECT(buf24[3] == 0x00 && buf24[4] == 0x00 && buf24[5] == 0xE0);

    // 4. 32-bit container with 24 valid bits preserves zero LSB padding.
    Format fmt24in32{96000, 1, 24, 4, Encoding::Pcm};
    uint8_t buf32[4] = {0x00, 0x00, 0x00, 0x40}; // 0x40000000 -> +0x400000 in 24-bit
    current = 0.25f;
    applyPcmGain(buf32, sizeof(buf32), fmt24in32, 0.25f, current, 1.0f);
    EXPECT(buf32[0] == 0x00 && buf32[1] == 0x00 && buf32[2] == 0x00 && buf32[3] == 0x10);

    // 5. Smooth ramp advances per frame without jumping.
    uint8_t rampBuf[8] = {0x00, 0x40, 0x00, 0x40, 0x00, 0x40, 0x00, 0x40}; // 2 stereo frames of +16384
    current = 0.0f;
    applyPcmGain(rampBuf, sizeof(rampBuf), fmt16, 1.0f, current, 0.25f);
    EXPECT(std::fabs(current - 0.5f) < 1e-5f);
    const int16_t f0 = static_cast<int16_t>(static_cast<uint16_t>(rampBuf[0]) | (static_cast<uint16_t>(rampBuf[1]) << 8));
    const int16_t f1 = static_cast<int16_t>(static_cast<uint16_t>(rampBuf[4]) | (static_cast<uint16_t>(rampBuf[5]) << 8));
    EXPECT(f0 == 4096 && f1 == 8192);

    // 6. Non-PCM (DoP / DSD) is never modified.
    Format fmtDop{176400, 2, 24, 4, Encoding::Dop};
    uint8_t dopBuf[8] = {0x00, 0xAA, 0x55, 0x05, 0x00, 0x11, 0x22, 0x05};
    uint8_t dopOrig[8];
    std::memcpy(dopOrig, dopBuf, sizeof(dopBuf));
    current = 0.25f;
    applyPcmGain(dopBuf, sizeof(dopBuf), fmtDop, 0.25f, current, 1.0f);
    EXPECT(std::memcmp(dopBuf, dopOrig, sizeof(dopBuf)) == 0);
}

int main() {
    fractionalRatesDoNotDrift();
    invalidFeedbackCannotOverrunEndpoint();
    threeByteFeedbackReadsAsTenFourteen();
    otherFixedPointLayoutIsRescaledOnce();
    clockAtTwiceTheRateIsNeverFollowedUnconfirmed();
    otherRateFamilyIsReported();
    packetsNeverExceedTheEndpoint();
    uac2RangeHonorsStepResolution();
    unverifiedRescaledFeedbackFallsBackToNominalWithoutHidingWrongFamily();
    completionWindowHandlesOver512ScatteredGaps();
    ringControllerStartsConservativePromotesAndLocksCeilingOnFault();
    applyPcmGainIsBitExactAtUnityAndScalesAllWidthsCleanly();
    dopMarkersAlternateAcrossTransfersAndUnderruns();
    dop32PaddingAndChannelMarkersMatch();
    nativeDsdAndPcmKeepOriginalDataAndUseDifferentSilence();
    ringBufferWrapAroundAndClear();
    primeTargetCoversInFlightWindow();
    completedPacketsAdvanceOnlyContiguousMusic();
    pauseAndRecoveryReserveOnlyUnresolvedFrames();
    ringRetainsDataUntilCompletion();
    handoffKeepsUnresolvedFramesAfterDisconnectOrTimeout();
    std::printf(failures ? "%d failure(s)\n" : "all passed\n", failures);
    return failures ? EXIT_FAILURE : EXIT_SUCCESS;
}
