import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.commons.math3.special.Gamma;

/** Comparison of synthetic reference vectors only. Never loaded into application code. */
class GammaReference {
    public static void main(String[] args) throws Exception {
        var rows=Files.readAllLines(Path.of(args[0]));
        if(rows.size()!=193)throw new AssertionError("Wrong vector count");
        double lo=0,hi=32;
        for(int i=0;i<64;i++){
            double mid=(lo+hi)/2;
            if(Gamma.regularizedGammaQ(2,mid)>.05)lo=mid;else hi=mid;
        }
        double anchor=(lo+hi)/2;
        double max=0;
        for(var line:rows.subList(1,rows.size())){
            var row=line.split(",");
            if(row.length!=4)throw new AssertionError("Malformed row");
            double grams=Double.parseDouble(row[0]), t95=Double.parseDouble(row[1]),
                    elapsed=Double.parseDouble(row[2]), expected=Double.parseDouble(row[3]);
            if(!Double.isFinite(grams)||!Double.isFinite(t95)||!Double.isFinite(elapsed)||
                    !Double.isFinite(expected)||grams<0||t95<=0||elapsed<0||expected<0||expected>grams)
                throw new AssertionError("Invalid fixture");
            double actual=grams*Gamma.regularizedGammaQ(2,elapsed/t95*anchor);
            if(!Double.isFinite(actual)||actual<0||actual>grams)throw new AssertionError("Invalid reference");
            max=Math.max(max,Math.abs(actual-expected));
        }
        if(max>1e-9)throw new AssertionError("Gamma mismatch: "+max);
        System.out.printf(java.util.Locale.ROOT,"PASS Apache Commons Math 3.6.1 Gamma reference on %d synthetic vectors; max difference %.3g fixture g%n",rows.size()-1,max);
    }
}
