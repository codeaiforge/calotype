// SPDX-License-Identifier: Apache-2.0
//! Generates the Kotlin bindings from the built library (tools/scripts/build-native.sh).

fn main() {
    uniffi::uniffi_bindgen_main()
}
