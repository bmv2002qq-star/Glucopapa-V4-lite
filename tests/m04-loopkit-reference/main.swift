import Foundation

// Run only with the exact public LoopKit pure shape using invented amounts and times.
guard CommandLine.arguments.count == 2 else { fatalError("missing fixture CSV") }
let lines = try String(contentsOfFile: CommandLine.arguments[1], encoding: .utf8)
    .split(separator: "\n")
guard lines.count == 161 else { fatalError("invalid fixture count") }
let model = PiecewiseLinearAbsorption()
var calibratedMax = 0.0
var directMax = 0.0
var mismatches = 0
for line in lines.dropFirst() {
    let row = line.split(separator: ",").compactMap { Double(String($0)) }
    guard row.count == 4, row.allSatisfy({ $0.isFinite }),
          row[0] >= 0, row[1] > 0, row[2] >= 0 else { fatalError("invalid fixture") }
    let totalDuration = model.absorptionTime(forPercentAbsorption: 0.95, atTime: row[1])
    let direct = model.unabsorbedCarbs(of: row[0], atTime: row[2], absorptionTime: row[1])
    let calibrated = model.unabsorbedCarbs(of: row[0], atTime: row[2], absorptionTime: totalDuration)
    let diff = abs(direct - row[3])
    calibratedMax = max(calibratedMax, abs(calibrated - row[3]))
    directMax = max(directMax, diff)
    if diff > 1e-8 { mismatches += 1 }
}
guard calibratedMax < 1e-9, mismatches > 0, directMax > 0.1 else {
    fatalError("expected calibrated parity and direct substitution mismatch: \(calibratedMax), \(directMax)")
}
print("PASS pinned LoopKit on \(lines.count - 1) synthetic vectors: calibrated max \(calibratedMax) fixture g; unconverted substitution differs in \(mismatches) cases")
