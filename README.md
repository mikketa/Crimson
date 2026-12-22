<div align="center">

<img src="docs/assets/crimson.svg" alt="Crimson" width="640">

**Minecraft: Java Edition 26.3, rewritten in [Blood](https://blood-lang.org).**

[Status](#status) · [Getting started](#getting-started) · [Roadmap](#roadmap) · [Contributing](CONTRIBUTING.md)

</div>

> [!WARNING]
> Nothing is playable yet. Only random number generation and terrain noise are ported.

## Status

| Module | Ported | Missing |
|---|---|---|
| [`util/mth`](port/util/mth.blood) | Functions used so far | Everything else |
| [`levelgen/random`](port/levelgen/random.blood) | Legacy and Xoroshiro generators, positional factories, gaussians | Codecs |
| [`levelgen/synth`](port/levelgen/synth.blood) | Perlin, simplex, noise stacks, normal noise | Smeared and blended noise, volume sampling, Nether variant, codecs |

277,024 values match Minecraft's own classes, bit for bit.

## Getting started

Install [Blood 0.0.19](https://github.com/anomalyco/blood#get-started), then:

```sh
git clone https://github.com/mikketa/crimson
cd crimson/port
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
- [ ] Density functions
- [ ] Blocks, chunks and raw Overworld terrain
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

<a href="https://github.com/mikketa/crimson/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=mikketa/crimson" alt="Contributors">
</a>

Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request. AI agents must also follow [AGENTS.md](AGENTS.md).

## License

Crimson's original work is licensed under the [GNU AGPL, version 3 or later](LICENSE). This license grants no rights to Minecraft's code or assets, which belong to Mojang and Microsoft.

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT. Minecraft is a trademark of Mojang Synergies AB.
