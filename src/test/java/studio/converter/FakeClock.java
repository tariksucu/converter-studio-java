package studio.converter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** A clock that only moves when the client sleeps (or a test moves it), and records the sleeps. */
final class FakeClock implements ConverterStudio.Sleeper {
  final AtomicLong nanos = new AtomicLong(1_000_000_000L);
  final List<Duration> sleeps = Collections.synchronizedList(new ArrayList<>());

  long now() {
    return nanos.get();
  }

  void advance(Duration duration) {
    nanos.addAndGet(duration.toNanos());
  }

  @Override
  public void sleep(Duration duration) {
    sleeps.add(duration);
    advance(duration);
  }

  ConverterStudio.Builder install(ConverterStudio.Builder builder) {
    return builder.sleeper(this).clock(this::now);
  }
}
