package org.glukopapa.v4.lite.working;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Internal SQLite payload encoding. No plan is promoted to a fact and no dose is calculated. */
final class WorkingFactPayload {
    private static final int MAX = 131_072;
    private static final int V1 = 1;
    private static final int MEAL = 1, INJECTION = 2;
    sealed interface Payload permits MealFact, InjectionFact {}
    record MealFact(FactCodec.Meal meal) implements Payload {
        MealFact { Objects.requireNonNull(meal); }
    }
    record InjectionFact(FactCodec.Injection injection) implements Payload {
        InjectionFact { Objects.requireNonNull(injection); }
    }

    /** The WORK plan is local to M02. A submitted fact cannot assert an unverified plan link. */
    static boolean supportedSubmission(Payload payload) {
        return payload instanceof InjectionFact || (payload instanceof MealFact meal && meal.meal().planId()==null);
    }

    static byte[] encode(Payload payload) {
        Objects.requireNonNull(payload);
        try {
            var buffer = new ByteArrayOutputStream();
            var out = new DataOutputStream(buffer);
            out.writeByte(V1);
            if (payload instanceof MealFact m) {
                out.writeByte(MEAL);
                nullable(out, m.meal().planId());
                out.writeInt(m.meal().items().size());
                for (var line : m.meal().items()) {
                    out.writeUTF(line.rowId());
                    out.writeUTF(line.productId());
                    out.writeUTF(line.source());
                    out.writeUTF(line.version());
                    out.writeUTF(line.unit().name());
                    number(out, line.portion());
                    var n = line.nutrients();
                    number(out, n.carbsG());
                    number(out, n.proteinG());
                    number(out, n.fatG());
                    number(out, n.kcal());
                    if (buffer.size() > MAX) throw new IllegalArgumentException("Payload limit");
                }
            } else if (payload instanceof InjectionFact f) {
                out.writeByte(INJECTION);
                var i = f.injection();
                out.writeUTF(i.medicationId());
                out.writeUTF(i.insulinClass().name());
                number(out, i.recordedUnits());
                nullable(out, i.mealFactId());
            } else throw new IllegalArgumentException("Unrecognized payload");
            return buffer.toByteArray();
        } catch (IOException e) { throw new IllegalArgumentException("Cannot encode payload", e); }
    }

    static Payload decode(byte[] bytes) {
        if (bytes == null || bytes.length < 3 || bytes.length > MAX)
            throw new IllegalArgumentException("Payload size");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readUnsignedByte() != V1) throw new IllegalArgumentException("Payload version");
            var payload = switch (in.readUnsignedByte()) {
                case MEAL -> {
                    var plan = nullable(in);
                    int n = in.readInt();
                    if (n < 1 || n > 500) throw new IllegalArgumentException("Item count");
                    var rows = new ArrayList<FactCodec.MealLine>(n);
                    for (int i = 0; i < n; i++) {
                        rows.add(new FactCodec.MealLine(in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(),
                            FactCodec.Unit.valueOf(in.readUTF()), number(in),
                            new FactCodec.Nutrients(number(in), number(in), number(in), number(in))));
                    }
                    yield new MealFact(new FactCodec.Meal(rows, plan));
                }
                case INJECTION -> new InjectionFact(new FactCodec.Injection(in.readUTF(),
                    FactCodec.InsulinClass.valueOf(in.readUTF()), number(in), nullable(in)));
                default -> throw new IllegalArgumentException("Payload kind");
            };
            if (in.available() != 0 || !Arrays.equals(bytes, encode(payload)))
                throw new IllegalArgumentException("Non-canonical payload");
            return payload;
        } catch (IOException e) { throw new IllegalArgumentException("Damaged payload", e); }
    }

    private static void nullable(DataOutputStream out, String value) throws IOException {
        out.writeByte(value == null ? 0 : 1);
        if (value != null) out.writeUTF(value);
    }
    private static String nullable(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 0 -> null;
            case 1 -> in.readUTF();
            default -> throw new IllegalArgumentException("Invalid presence flag");
        };
    }
    private static void number(DataOutputStream out, BigDecimal value) throws IOException {
        // Scientific notation here is canonical binary storage only, not a displayed value.
        nullable(out, value == null ? null : value.stripTrailingZeros().toString());
    }
    private static BigDecimal number(DataInputStream in) throws IOException {
        var raw = nullable(in);
        if (raw == null) return null;
        if (raw.length() > 100 || !raw.matches("-?[0-9]+(?:\\.[0-9]+)?(?:E[+-]?[0-9]{1,3})?"))
            throw new IllegalArgumentException("Invalid number");
        var value = new BigDecimal(raw);
        // FactCodec limits the submitted representation; expanded exact storage form stays valid.
        return value.scale() < -32 ? value.setScale(-32) : value;
    }
}
