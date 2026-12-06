package com.wifidiag.fingerprint.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.wifidiag.fingerprint.R;

/** 第三、四阶段页面的占位内容。 */
public class PlaceholderFragment extends Fragment {

    private static final String ARG_TITLE = "title";
    private static final String ARG_DESC = "desc";
    private static final String ARG_ICON = "icon";

    public static PlaceholderFragment newInstance(String title, String desc,
                                                 @DrawableRes int iconRes) {
        PlaceholderFragment fragment = new PlaceholderFragment();
        Bundle args = new Bundle();
        args.putString(ARG_TITLE, title);
        args.putString(ARG_DESC, desc);
        args.putInt(ARG_ICON, iconRes);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_placeholder, container, false);
        Bundle args = getArguments();
        TextView title = view.findViewById(R.id.txt_title);
        TextView desc = view.findViewById(R.id.txt_desc);
        ImageView icon = view.findViewById(R.id.img_icon);
        if (args != null) {
            title.setText(args.getString(ARG_TITLE, ""));
            desc.setText(args.getString(ARG_DESC, ""));
            icon.setImageResource(args.getInt(ARG_ICON, R.drawable.ic_model));
        }
        return view;
    }
}
