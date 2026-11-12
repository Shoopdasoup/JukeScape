package com.jukescape;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;
import net.runelite.client.plugins.Plugin;

/**
 * Launches RuneLite in developer mode with JukeScape, plus the YouTube add-on when it's there (it's kept out of the
 * repository, see the README).
 */
public class JukeScapePluginTest
{
	private static final String YOUTUBE_ADDON = "com.jukescape.youtube.JukeScapeYouTubePlugin";

	@SuppressWarnings("unchecked")
	public static void main(String[] args) throws Exception
	{
		Class<? extends Plugin> youTube = null;
		try
		{
			youTube = (Class<? extends Plugin>) Class.forName(YOUTUBE_ADDON);
		}
		catch (ClassNotFoundException e)
		{
			System.out.println("JukeScape YouTube add-on not found, starting without it");
		}
		if (youTube != null)
		{
			ExternalPluginManager.loadBuiltin(JukeScapePlugin.class, youTube);
		}
		else
		{
			ExternalPluginManager.loadBuiltin(JukeScapePlugin.class);
		}
		RuneLite.main(args);
	}
}
