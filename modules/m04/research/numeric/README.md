# Numerical COB fixture
No Android or WORK target includes this directory. It is an offline-only JVM test component for fictional data, not an algorithm for treatment or a complete history reconstruction.

- Gamma uses Apache Commons Math 3.6.1, temporary dependency pinned by SHA-256; the dependency's own Apache 2.0 notice stays in its JAR.
- The static Loop rate profile references pinned [LoopKit CarbMath.swift](https://github.com/LoopKit/LoopKit/blob/3e828cd22bb24098ec0fff5dd4e208f9c3ae0934/LoopKit/CarbKit/CarbMath.swift). Its MIT notice is retained. The integration is newly written and does not embed the Q14 source.
- Both shapes are tested against public reference vectors. The fixture requires an independently pinned inventory, version and coverage. Empty or mismatched rows yield no numeric result; known zero remains distinct. The result is a range for synthetic rows, not real COB or a dosing input.

The batch acceptance regenerates 52 fictional inventories and Gamma/Loop bounds using Python integration of independent normalized rate tails. Compare against the JVM implementation after inventory admission; no archived code or output file is needed.
