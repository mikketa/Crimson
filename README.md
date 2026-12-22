<div align="center">

<img src="docs/assets/crimson.svg" alt="Crimson" width="640">

**Minecraft: Java Edition 26.3, rewritten in [Blood](https://blood-lang.org).**

[Status](#status) · [Getting started](#getting-started) · [Roadmap](#roadmap) · [Contributing](CONTRIBUTING.md)

</div>

> [!WARNING]
> Nothing is playable yet. Only random number generation, noise and the shape of Overworld terrain are ported.

## Status

| Module | Ported | Missing |
|---|---|---|
| [`util/mth`](port/util/mth.blood) | Functions used so far | Everything else |
| [`levelgen/random`](port/levelgen/random.blood) | Legacy and Xoroshiro generators, positional factories, gaussians | Codecs |
| [`levelgen/synth`](port/levelgen/synth.blood) | Perlin, simplex, smeared and blended noise, noise stacks, normal noise | Nether variant, codecs |
| [`levelgen/density`](port/levelgen/density.blood) | Every density function the Overworld uses, sampled by point or by volume, with caches | `pow`, rounding, End islands, distance to a point, blending with old chunks, structure terrain |
| [`levelgen/density_json`](port/levelgen/density_json.blood) | Density functions and noises read from your copy of the game | Dimensions with the legacy generator |

824,326 values match Minecraft's own classes, bit for bit, including the full terrain density of three Overworld chunks.

## Getting started

Install [Blood 0.0.19](https://github.com/anomalyco/blood#get-started), then:

```sh
git clone https://github.com/mikketa/Crimson
cd Crimson/port
blood test
```

To compare the port with the game:

```sh
MC_JAR=path/to/26.3.jar MC_LIBS=path/to/libraries MC_JAVA=path/to/jdk-25 ./tools/parity.sh
```

> [!TIP]
> `MC_JAR` and `MC_LIBS` are in the `versions/26.3` and `libraries` folders of your Minecraft installation.

## Roadmap

- [x] Random number generation and noise
- [x] Overworld density functions
- [ ] Blocks, chunks and raw Overworld terrain
- [ ] Nether and End density functions
- [ ] Biomes, surface rules, caves and structures
- [ ] World files that open in Minecraft
- [ ] Minimal server for the official client
- [ ] Entities, redstone and AI
- [ ] Client and rendering

## Minecraft account

> [!IMPORTANT]
> Playing will require a Microsoft account that owns Minecraft: Java Edition. Crimson ships no game files: they will be prepared from your own copy.

Development builds will have an offline, local-only mode. It will not be included in releases.

## Contributors

<a href="https://github.com/mikketa/Crimson/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=mikketa/Crimson" alt="Contributors">
</a>

Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request. AI agents must also follow [AGENTS.md](AGENTS.md).

## License

Crimson's original work is licensed under the [GNU AGPL, version 3 or later](LICENSE). This license grants no rights to Minecraft's code or assets, which belong to Mojang and Microsoft.

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT. Minecraft is a trademark of Mojang Synergies AB.
