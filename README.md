# Viešojo transporto bilietų DApp

VU BGT 4-oji praktinė užduotis. Viešojo transporto bilietų DApp su Android programėle ir .NET diegimo CLI.

| Versija | Pakeitimai |
|---|---|
| `v0.1` | Vietinis diegimas ir pirmieji automatiniai testai |
| `v0.2` | Sepolia diegimas ir papildomi testai |
| `v0.3` | Diegimo patikros komanda ir testai atmestiems ETH pervedimams |

## Įrankių palyginimas

| Užduoties pavyzdyje | Projekte | Paskirtis |
|---|---|---|
| Hardhat kompiliavimas ir testai | Forge | Sukuria ABI ir baitinį kodą, vykdo Solidity testus. |
| Hardhat vietinis mazgas | Anvil | Paleidžia vietinį tinklą su testinėmis paskyromis. |
| ethers.js | Nethereum (.NET) | Diegia sutartį, laukia kvitų ir skaito duomenis per RPC. |

## Paleidimas

Naudojami .NET SDK 11.0.100, Nethereum 7.0.0, Foundry 1.10.1 ir Solidity 0.8.39. Komandas vykdykite iš projekto šaknies. [SDK nustatymai](global.json) · [Foundry nustatymai](foundry.toml)

```sh
dotnet restore
forge build
```

### Vietinis tinklas

Pirmame terminale paleiskite Anvil. RPC adresas `http://127.0.0.1:8545`, tinklo ID `31337`.

```sh
anvil --host 127.0.0.1 --port 8545 --chain-id 31337 --hardfork prague
```

Anvil paruošia vietines paskyras su testiniais ETH. Operatorius yra #0, kontrolierius #1, keleiviai #2 ir #3. Palikite Anvil veikiantį ir antrame terminale paleiskite diegimą. [Anvil dokumentacija](https://www.getfoundry.sh/anvil/index.html#default-accounts)

```sh
dotnet run --project src/TransitTicketing.Cli -- deploy-local
dotnet run --project src/TransitTicketing.Cli -- check-deployment local
```

Paleidus Anvil iš naujo, pakartokite `deploy-local` ir atnaujinkite `deployment.json`. Grąžinimo terminą po pirkimo galima patikrinti komanda `dotnet run --project src/TransitTicketing.Cli -- advance-time 601`.

### Sepolia

Tinklo ID `11155111`. Numatytasis RPC adresas `https://ethereum-sepolia-rpc.publicnode.com`. Demonstracijai naudotos šios viešosios paskyros.

| Paskyra | Viešasis adresas |
|---|---|
| Operatorius | `0x3996E385d7266199Ac9F59635e831539D4191671` |
| Kontrolierius | `0xdECd73F639DD8E5C117B77f6AC97CF114d260d41` |
| Keleivis A | `0xED85631Da9D5117B745D0fF263Da6506d5095b9E` |
| Keleivis B | `0xA7ea677b64471194ECaf5dcb5B42b54Ff475f063` |
| Finansavimo piniginė | `0x7471730a98b131D1D0C27541c2b5CC8113ee9B8d` |

Papildykite naudojamas paskyras Sepolia ETH. Diegimui importuokite operatorių, o gas scenarijui papildomai importuokite kontrolierių ir vieną keleivį.

```powershell
cast wallet import transit-sepolia-operator --interactive
# Tik gas scenarijui
cast wallet import transit-sepolia-inspector --interactive
cast wallet import transit-sepolia-passenger --interactive
```

#### Diegimas

Įveskite kontrolieriaus adresą ir operatoriaus piniginės failo slaptažodį.

```powershell
$keystores = Join-Path $env:USERPROFILE '.foundry\keystores'
$inspectorAddress = Read-Host 'Kontrolieriaus viešasis adresas'
dotnet run --project src/TransitTicketing.Cli -- deploy-sepolia "$keystores\transit-sepolia-operator" $inspectorAddress
dotnet run --project src/TransitTicketing.Cli -- check-deployment sepolia
```

#### Gas analizė

Komanda sukuria atskirą diegimą ir išveda matavimus terminale.

```powershell
dotnet run --project src/TransitTicketing.Cli -- gas-scenario --sepolia "$keystores\transit-sepolia-operator" "$keystores\transit-sepolia-inspector" "$keystores\transit-sepolia-passenger"
```

Sepolia matavimai atlikti 2026-12-16 su versija `170aa3f`. Diegimo blokas `12352018`, bilietas 0,001 ETH ir 5 min., grąžinimo langas 600 s, bauda 0,01 ETH. [Matavimų sutartis](https://sepolia.etherscan.io/address/0x159a286ec125336408999a026df03aafb7f809c6) · [Diegimo kvitas](https://sepolia.etherscan.io/tx/0x8b42d06cfc5804a36dc078f54f1c8a78a55df3d97d7dd1ac9e0ecc7ea9f2ef1d)

| Veiksmas | Keičiami duomenys | `gasUsed` | `effectiveGasPrice` (wei/gas) | Kvitas |
|---|---|---:|---:|---|
| Pridėti tipą (`addTicketType`) | Įrašomas bilieto tipas, kaina ir galiojimo trukmė | 461 912 | 164 838 | [Kvitas](https://sepolia.etherscan.io/tx/0xd11fde6b5b176ad9251f8cd7a86c102408142290a231f731ffbfa044191f0476) |
| Pirmas pirkimas (`buyTicket`) | Sukuriamas bilietas #0 ir įrašoma grąžintina suma | 696 725 | 173 817 | [Kvitas](https://sepolia.etherscan.io/tx/0xc24c0cf081293bf0541b22635016ca0e000eb14bf5fe3fc355712c91b866f72a) |
| Antras pirkimas (`buyTicket`) | Sukuriamas bilietas #1 ir padidinama grąžintina suma | 510 885 | 168 593 | [Kvitas](https://sepolia.etherscan.io/tx/0x4b7de98aa94dd52c8c6b1b2a402c058886333ffe176ceff0a2370b9337fdd799) |
| Grąžinti bilietą (`refund`) | Bilietas #1 pažymimas grąžintu ir pervedama jo kaina | 62 099 | 164 467 | [Kvitas](https://sepolia.etherscan.io/tx/0xb033156f46ae933e960e7d3eb4fed5790a1ec5714273e368adaa930bffd2cc2d) |
| Skirti baudą (`issueFine`) | Sukuriamas baudos įrašas ir papildomas keleivio baudų sąrašas | 689 027 | 158 771 | [Kvitas](https://sepolia.etherscan.io/tx/0xa143d7cac30503477317ff0a3855791c9e87295cf715a61eae6d7a685e16de1a) |
| Sumokėti baudą (`payFine`) | Bauda pažymima sumokėta ir įskaitomos pajamos | 153 280 | 161 329 | [Kvitas](https://sepolia.etherscan.io/tx/0xa7876a0ca024c15d612adab0acd63bca1612a68ba9555f00d5c784ff637bc255) |
| Aktyvuoti bilietą (`activate`) | Nustatomas bilieto #0 galiojimas ir įskaitomos pajamos | 168 269 | 158 668 | [Kvitas](https://sepolia.etherscan.io/tx/0x5b5700ea4c9270f0e4587fe469243c59e0262b2b27f844657f94f3a46fc2e0e9) |
| Išsiimti pajamas (`withdraw`) | Sumažinamos sukauptos pajamos ir lėšos pervedamos operatoriui | 41 613 | 155 841 | [Kvitas](https://sepolia.etherscan.io/tx/0x856518ce8d3f4e30ecf62a8ee08759c641d56ffdfc374936e68b5e69a9838942) |

Antras pirkimas sunaudojo 185 840 mažiau gas, nes bilietų sąrašas ir grąžintina suma jau buvo įrašyti. Baudos skyrimas sukuria įrašą, o mokėjimas jį atnaujina.

**Pirmo pirkimo tinklo mokestis** pagal kvitą yra `gasUsed × effectiveGasPrice = 696 725 × 173 817 = 121 102 649 325 wei`, arba **0,000000121102649325 ETH**. Bilieto kaina buvo **0,001 ETH**. [Pirkimo kvitas](https://sepolia.etherscan.io/tx/0xc24c0cf081293bf0541b22635016ca0e000eb14bf5fe3fc355712c91b866f72a)

**`eth_call` ir `activate`.** `hasValidTicket` tik skaito būseną be transakcijos ir mokesčio. Rezultatas buvo `false` bloke `12352026` ir `true` bloke `12352027`. Pasirašyta `activate(0)` transakcija pakeitė bilieto būseną ir sunaudojo **168 269 gas**. [Aktyvavimo kvitas](https://sepolia.etherscan.io/tx/0x5b5700ea4c9270f0e4587fe469243c59e0262b2b27f844657f94f3a46fc2e0e9)

### Android paruošimas

- **`localDebug`**. Nukopijuokite `out/local/deployment.json` į `android/app/src/local/assets/` ir paleiskite `adb reverse tcp:8545 tcp:8545`. Į MetaMask importuokite Anvil raktus vietiniam bandymui.
- **`sepoliaDebug`**. Nukopijuokite `out/sepolia/deployment.json` į `android/app/src/sepolia/assets/` ir įrašykite `SEPOLIA_RPC_URL` į `android/local.properties`.

Faile `android/local.properties` nustatykite `REOWN_PROJECT_ID`. MetaMask pasirinkite tą patį tinklą ir demonstracinę paskyrą. Android adresą ir tinklo ID gauna iš `deployment.json`, o ABI aprašyta [Abi.kt](android/app/src/main/java/lt/vu/transitticket/chain/Abi.kt).

## Backend testai ir v0.3 palyginimas

```sh
forge test
dotnet test
forge coverage --report summary
```

| Patikra | `v0.2` | `v0.3` |
|---|---:|---:|
| Praėję Forge testai | 15 | 17 |
| Praėję xUnit testai | 1 | 9 |
| Instrukcijų padengimas | 161 / 167 (96,41 %) | 162 / 167 (97,01 %) |
| Šakų padengimas | 24 / 30 (80,00 %) | 25 / 30 (83,33 %) |

`v0.2` (`bd34330`) ir `v0.3` (`170aa3f`) sutartys praeina abu naujus atmestų ETH pervedimų testus.

## v0.3 patobulinimai

| Autorius | DI modelis | Pasiūlymas | Sprendimas | Priežastis ir patikra |
|---|---|---|---|---|
| Ignas Šimaitis | GPT-6 (OpenAI Codex) | Pridėti `check-deployment` | Priimta | Išbandyta Anvil ir Sepolia. Aptinka trūkstamą failą, netinkamą tinklą ir pasenusį adresą. |
| Ignas Šimaitis | GPT-6 (OpenAI Codex) | Papildyti testus | Priimta | Forge tikrina apskaitą po atmesto pervedimo. xUnit tikrina diegimo duomenis. |
| Ignas Šimaitis | GPT-6 (OpenAI Codex) | Optimizuoti `Fine` ir pridėti `settleMany` | Atmesta | Reikėtų keisti sutarties baitinį kodą ir diegti iš naujo. |

## Indėliai

| Narys | Indėlis |
|---|---|
| Ignas Šimaitis | .NET CLI, vietinis ir Sepolia diegimas, sutarties įgyvendinimas |
| Aivaras | Android programėlė, MetaMask integracija, naudotojo sąsaja, sutarties idėja ir įgyvendinimas |
