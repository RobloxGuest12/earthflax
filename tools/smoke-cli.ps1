# Non-interactive smoke test for the earthflax CLI entry points.
# Runs each main class with a throwaway data dir and piped stdin.
$java = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot\bin\java.exe'
$cp   = 'C:\Users\pixel\projects\earthflax\cli\build\install\earthflax\lib\*'
$data = 'C:\ef-smoke'

function Run($main, $inputLines) {
    Write-Host "=== $main ==="
    $inputLines | & $java "-Dearthflax.dataDir=$data" -cp $cp $main 2>&1 |
        Select-Object -First 30
    Write-Host ""
}

# Home menu: "0" is an invalid number (error expected), "e" exits
Run 'com.earthflax.cli.EarthflaxCli' @('0', 'e')

# Help: prints static text and exits
Run 'com.earthflax.cli.HelpCmd' @('')

# Settings editor: "x" discards and exits
Run 'com.earthflax.common.settings.SettingsCli' @('x')

# Favorites: "0" exits
Run 'com.earthflax.common.networking.BookmarksCli' @('0')

# Recently joined: "0" exits
Run 'com.earthflax.common.networking.RecentCli' @('0')

# Player profile: create identity "SmokeTest", then "0" to exit
Run 'com.earthflax.common.identity.PlayerProfileCli' @('SmokeTest', '0')

# Server hoster: "c" create, name "SmokeServer", "0" exit
Run 'com.earthflax.server.ServerHosterCli' @('c', 'SmokeServer', '0')

# Studio: "n" new project "SmokeWorld", "1" place brick at 4.0 4.0, "s" save, "q" quit
Run 'com.earthflax.studio.StudioMain' @('n', 'SmokeWorld', '1', '4.0', '4.0', 's', 'q')

# Game browser: "0" exits (LAN scan may time out; that is fine)
Run 'com.earthflax.game.GameBrowser' @('0')

# Server browser: "0" exits
Run 'com.earthflax.server.ServerBrowser' @('0')

Write-Host "ALL SMOKE TESTS DONE (data dir: $data)"
