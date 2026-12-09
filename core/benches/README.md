# Benchmarks

Criterion benches live in each crate (`crates/<crate>/benches/`) so they can use the crate privately. Run all with:

```bash
cargo bench --workspace
```

CI uploads `target/criterion` as an artifact. On-device numbers come from `calotype bench` (see docs/performance-budgets.md).
