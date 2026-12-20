# Accepts the Android SDK licences by answering "y" to sdkmanager's prompts.
# Runs sdkmanager's Java class directly: its .bat wrapper does not pass piped input through.
# Usage: sdk-licenses.ps1 -Java <java.exe> -Sdk <sdk root>
param([Parameter(Mandatory)] [string] $Java, [Parameter(Mandatory)] [string] $Sdk)

$tools = Join-Path $Sdk 'cmdline-tools\latest'
$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = $Java
$psi.Arguments = "`"-Dcom.android.sdklib.toolsdir=$tools`" -classpath `"$tools\lib\sdkmanager-classpath.jar`" com.android.sdklib.tool.sdkmanager.SdkManagerCli `"--sdk_root=$Sdk`" --licenses"
$psi.UseShellExecute = $false
$psi.RedirectStandardInput = $true
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$p = [System.Diagnostics.Process]::Start($psi)
$errTask = $p.StandardError.ReadToEndAsync()
# Answer every prompt; extra answers are ignored once sdkmanager exits.
for ($i = 0; $i -lt 40; $i++) {
    try { $p.StandardInput.WriteLine('y'); $p.StandardInput.Flush() } catch { break }
}
try { $p.StandardInput.Close() } catch { }
$out = $p.StandardOutput.ReadToEnd()
$p.WaitForExit()
($out -split "`n" | Where-Object { $_ -match 'accepted|licen' } | Select-Object -Last 3) -join "`n"
exit $p.ExitCode
