package studio.converter;

import java.time.Instant;
import java.util.Map;

/** The account of the API key ({@code GET /v1/account}): its plan, credits and limits. */
public final class Account {
  private final String email;
  private final String plan;
  private final boolean allApps;
  private final int credits;
  private final Allowance allowance;
  private final int packs;
  private final Instant renewsAt;
  private final Long maxFileBytes;
  private final Long maxMediaSeconds;
  private final Wallet wallet;
  private final Map<String, Object> raw;

  private Account(Map<String, Object> body) {
    String email = Values.string(body, "email");
    String plan = Values.string(body, "plan");
    Integer credits = Values.integer(body, "credits");
    Integer packs = Values.integer(body, "packs");
    Map<String, Object> allowance = Json.asObject(body.get("allowance"));
    Object wallet = body.get("wallet");
    this.email = email != null ? email : "";
    this.plan = plan != null ? plan : "";
    this.allApps = Values.isTrue(body, "allApps");
    this.credits = credits != null ? credits : 0;
    this.allowance = allowance.isEmpty() ? null : new Allowance(allowance);
    this.packs = packs != null ? packs : 0;
    this.renewsAt = Values.time(body, "renewsAt");
    this.maxFileBytes = Values.whole(body, "maxFileBytes");
    this.maxMediaSeconds = Values.whole(body, "maxMediaSeconds");
    this.wallet = wallet instanceof Map ? new Wallet(Json.asObject(wallet)) : null;
    this.raw = body;
  }

  static Account fromApi(Map<String, Object> body) {
    return new Account(body);
  }

  /**
   * The account's e-mail address.
   *
   * @return the address
   */
  public String email() {
    return email;
  }

  /**
   * The plan.
   *
   * @return {@code "free"}, {@code "pro"} or {@code "premium"}
   */
  public String plan() {
    return plan;
  }

  /**
   * Whether the account has Converter Studio on every platform (the app plan, Pro or Premium).
   *
   * @return {@code true} when it does
   */
  public boolean allApps() {
    return allApps;
  }

  /**
   * The credits left: the plan's plus packs.
   *
   * @return credits
   */
  public int credits() {
    return credits;
  }

  /**
   * The plan's credits this period.
   *
   * @return the allowance, or {@code null}
   */
  public Allowance allowance() {
    return allowance;
  }

  /**
   * The credits left in packs (they never expire).
   *
   * @return credits
   */
  public int packs() {
    return packs;
  }

  /**
   * When the plan's credits renew.
   *
   * @return the time, or {@code null}
   */
  public Instant renewsAt() {
    return renewsAt;
  }

  /**
   * The largest file the plan takes.
   *
   * @return bytes, or {@code null}
   */
  public Long maxFileBytes() {
    return maxFileBytes;
  }

  /**
   * The longest audio or video the plan takes.
   *
   * @return seconds, or {@code null}
   */
  public Long maxMediaSeconds() {
    return maxMediaSeconds;
  }

  /**
   * The web wallet, which pays for cloud work past the credits when allowed.
   *
   * @return the wallet, or {@code null} when the account has none
   */
  public Wallet wallet() {
    return wallet;
  }

  /**
   * The JSON object this account was read from.
   *
   * @return an unmodifiable map of the API's fields
   */
  public Map<String, Object> raw() {
    return raw;
  }

  @Override
  public String toString() {
    return "Account[plan=" + plan + ", credits=" + credits + "]";
  }

  /** The plan's credits this period. */
  public static final class Allowance {
    private final int used;
    private final int limit;
    private final String per;

    private Allowance(Map<String, Object> body) {
      Integer used = Values.integer(body, "used");
      Integer limit = Values.integer(body, "limit");
      String per = Values.string(body, "per");
      this.used = used != null ? used : 0;
      this.limit = limit != null ? limit : 0;
      this.per = per != null ? per : "";
    }

    /**
     * The credits used this period.
     *
     * @return credits
     */
    public int used() {
      return used;
    }

    /**
     * The plan's credits per period.
     *
     * @return credits
     */
    public int limit() {
      return limit;
    }

    /**
     * The period.
     *
     * @return {@code "day"} or {@code "month"}
     */
    public String per() {
      return per;
    }

    @Override
    public String toString() {
      return "Allowance[used=" + used + ", limit=" + limit + ", per=" + per + "]";
    }
  }

  /** The web wallet, which pays for cloud work past the credits when allowed. */
  public static final class Wallet {
    private final long balanceMicros;
    private final boolean pays;

    private Wallet(Map<String, Object> body) {
      Long balance = Values.whole(body, "balanceMicros");
      this.balanceMicros = balance != null ? balance : 0;
      this.pays = Values.isTrue(body, "pays");
    }

    /**
     * The balance.
     *
     * @return millionths of a US dollar
     */
    public long balanceMicros() {
      return balanceMicros;
    }

    /**
     * Whether the wallet pays once the credits run out.
     *
     * @return {@code true} when it does
     */
    public boolean pays() {
      return pays;
    }

    @Override
    public String toString() {
      return "Wallet[balanceMicros=" + balanceMicros + ", pays=" + pays + "]";
    }
  }
}
