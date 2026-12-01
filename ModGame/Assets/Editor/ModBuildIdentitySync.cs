using Game1;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;

[InitializeOnLoad]
public class ModBuildIdentitySync : IPreprocessBuildWithReport
{
	public int callbackOrder
	{
		get
		{
			return 0;
		}
	}

	static ModBuildIdentitySync()
	{
		Apply();
	}

	public void OnPreprocessBuild(BuildReport report)
	{
		Apply();
	}

	[MenuItem("Mod/Apply Build Identity")]
	public static void Apply()
	{
		bool changed = false;
		changed |= SetProductName(ServerListScreen.ModProductName);
		changed |= SetApplicationIdentifier(BuildTargetGroup.Android, ServerListScreen.ModApplicationIdentifier);
		changed |= SetApplicationIdentifier(BuildTargetGroup.Standalone, ServerListScreen.ModApplicationIdentifier);
		changed |= SetApplicationIdentifier(BuildTargetGroup.iOS, ServerListScreen.ModApplicationIdentifier);

		if (changed)
		{
			AssetDatabase.SaveAssets();
		}
	}

	private static bool SetProductName(string productName)
	{
		if (PlayerSettings.productName == productName)
		{
			return false;
		}
		PlayerSettings.productName = productName;
		return true;
	}

	private static bool SetApplicationIdentifier(BuildTargetGroup targetGroup, string applicationIdentifier)
	{
		if (PlayerSettings.GetApplicationIdentifier(targetGroup) == applicationIdentifier)
		{
			return false;
		}
		PlayerSettings.SetApplicationIdentifier(targetGroup, applicationIdentifier);
		return true;
	}
}
